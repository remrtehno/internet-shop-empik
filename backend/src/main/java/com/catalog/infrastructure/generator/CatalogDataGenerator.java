package com.catalog.infrastructure.generator;

import com.catalog.attribute.AttributeType;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyIn;
import org.postgresql.copy.CopyManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Generates a reproducible catalog (fixed seed, fixed reference timestamp) directly with JDBC: metadata with batched
 * inserts, dictionary values, products and attribute values with PostgreSQL {@code COPY}. Explicit ids are used so
 * that rows can reference each other without round trips; identity sequences are moved past them afterwards.
 *
 * <p>Every generated ACTIVE product has all effective required attributes; DRAFT products are split between complete
 * and incomplete ones. Products and their values are committed in chunks so the load does not build one huge
 * transaction; an interrupted load leaves a partial catalog that is replaced by re-running in {@code reset} mode.
 */
@Component
public class CatalogDataGenerator {

    private static final Logger log = LoggerFactory.getLogger(CatalogDataGenerator.class);

    private static final Instant REFERENCE_TIME = Instant.parse("2026-12-01T00:00:00Z");
    private static final int PRODUCT_CHUNK = 10_000;
    private static final int MAX_DEPTH = 5;
    private static final DateTimeFormatter COPY_TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssxxx");

    public static final String INVARIANT_VIOLATIONS_SQL = """
            WITH RECURSIVE ancestry AS (
                SELECT c.id AS category_id, c.id AS ancestor_id, c.parent_id, 0 AS depth FROM category c
                UNION ALL
                SELECT a.category_id, p.id, p.parent_id, a.depth + 1
                FROM ancestry a JOIN category p ON p.id = a.parent_id
                WHERE a.depth < 64
            ), required_attribute AS (
                SELECT DISTINCT a.category_id, ca.attribute_id
                FROM ancestry a JOIN category_attribute ca ON ca.category_id = a.ancestor_id
                WHERE ca.required
            )
            SELECT count(DISTINCT p.id)
            FROM product p
            JOIN required_attribute ra ON ra.category_id = p.category_id
            WHERE p.status = 'ACTIVE'
              AND NOT EXISTS (SELECT 1 FROM product_attribute_value v
                              WHERE v.product_id = p.id AND v.attribute_id = ra.attribute_id)
            """;

    private final DataSource dataSource;

    public CatalogDataGenerator(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public record Report(long categories, long attributes, long dictionaryValues, long products, long values,
                         long activeProducts, long invariantViolations, long millis) {
    }

    private record Dict(long id, String name, long firstValueId, int size, double[] cumulativeWeights) {
    }

    private record Template(String name, AttributeType type, boolean multi, String dictionary,
                            double min, double max, int scale) {
    }

    private record Attr(long id, String code, Template template, Dict dict) {
    }

    private record Assignment(Attr attr, boolean required) {
    }

    private static final class Cat {
        final long id;
        final String name;
        final Cat parent;
        final int depth;
        final int root;
        final List<Cat> children = new ArrayList<>();
        final List<Assignment> own = new ArrayList<>();
        List<Assignment> effective;

        Cat(long id, String name, Cat parent, int root) {
            this.id = id;
            this.name = name;
            this.parent = parent;
            this.depth = parent == null ? 0 : parent.depth + 1;
            this.root = root;
        }

        String baseName() {
            Cat c = this;
            while (c.depth > 1) {
                c = c.parent;
            }
            return c.name;
        }
    }

    public boolean catalogIsEmpty() {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT (SELECT count(*) FROM category) + (SELECT count(*) FROM product)")) {
            rs.next();
            return rs.getLong(1) == 0;
        } catch (SQLException e) {
            throw new IllegalStateException("Could not inspect catalog", e);
        }
    }

    public void truncateCatalog() {
        execute("TRUNCATE bulk_job_item, bulk_job, product_attribute_value, product, category_attribute, attribute, "
                + "dictionary_value, dictionary, category RESTART IDENTITY CASCADE");
    }

    public Report generate(DatasetProfile profile, long seed) {
        long started = System.currentTimeMillis();
        Random random = new Random(seed);
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            CopyManager copy = connection.unwrap(PGConnection.class).getCopyAPI();

            Map<String, Dict> dictionaries = insertDictionaries(connection, copy, profile, random);
            List<Attr> attributes = insertAttributes(connection, profile, dictionaries);
            List<Cat> categories = buildCategoryTree(profile, random);
            assignAttributes(categories, attributes, random);
            insertCategories(connection, categories);
            connection.commit();
            log.info("Generated metadata: {} dictionaries, {} attributes, {} categories",
                    dictionaries.size(), attributes.size(), categories.size());

            long values = insertProducts(connection, copy, profile, categories, random);

            for (String table : List.of("category", "dictionary", "dictionary_value", "attribute", "product")) {
                try (Statement s = connection.createStatement()) {
                    s.execute("SELECT setval(pg_get_serial_sequence('" + table + "', 'id'), "
                            + "(SELECT coalesce(max(id), 1) FROM " + table + "))");
                }
            }
            connection.commit();
            connection.setAutoCommit(true);
            try (Statement s = connection.createStatement()) {
                s.execute("ANALYZE");
            }
            Report report = new Report(categories.size(), attributes.size(), count(connection, "dictionary_value"),
                    profile.products, values,
                    queryLong(connection, "SELECT count(*) FROM product WHERE status = 'ACTIVE'"),
                    queryLong(connection, INVARIANT_VIOLATIONS_SQL), System.currentTimeMillis() - started);
            if (report.invariantViolations() != 0) {
                throw new IllegalStateException("Generated data violates the ACTIVE invariant: " + report);
            }
            return report;
        } catch (SQLException e) {
            throw new IllegalStateException("Data generation failed", e);
        }
    }

    // ------------------------------------------------------------------ dictionaries

    private Map<String, Dict> insertDictionaries(Connection connection, CopyManager copy, DatasetProfile profile,
                                                 Random random) throws SQLException {
        Map<String, List<String>> source = new LinkedHashMap<>();
        source.put("Publishers", publishers(profile.publisherValues));
        source.put("Brands", brands());
        source.put("Languages", NamePools.LANGUAGES);
        source.put("Countries", NamePools.COUNTRIES);
        source.put("Colors", NamePools.COLORS);
        source.put("Materials", NamePools.MATERIALS);
        source.put("Book formats", NamePools.FORMATS);
        source.put("Genres", NamePools.GENRES);
        source.put("Sizes", NamePools.SIZES);
        source.put("Energy classes", NamePools.ENERGY_CLASSES);
        source.put("Age groups", NamePools.AGE_GROUPS);

        Map<String, Dict> result = new LinkedHashMap<>();
        long dictionaryId = 1;
        long valueId = 1;
        StringBuilder rows = new StringBuilder();
        try (PreparedStatement ps = connection.prepareStatement("INSERT INTO dictionary (id, name) VALUES (?, ?)")) {
            for (Map.Entry<String, List<String>> entry : source.entrySet()) {
                List<String> values = new ArrayList<>(entry.getValue());
                Collections.shuffle(values, random);
                ps.setLong(1, dictionaryId);
                ps.setString(2, entry.getKey());
                ps.addBatch();
                for (int i = 0; i < values.size(); i++) {
                    rows.append(valueId + i).append('\t').append(dictionaryId).append('\t')
                            .append(escape(values.get(i))).append('\n');
                }
                result.put(entry.getKey(), new Dict(dictionaryId, entry.getKey(), valueId, values.size(),
                        zipfWeights(values.size(), 1.05)));
                valueId += values.size();
                dictionaryId++;
            }
            ps.executeBatch();
        }
        copyIn(copy, "COPY dictionary_value (id, dictionary_id, value) FROM STDIN", rows);
        return result;
    }

    private static List<String> publishers(int count) {
        List<String> values = new ArrayList<>(count);
        outer:
        for (String suffix : NamePools.PUBLISHER_SUFFIXES) {
            for (String noun : NamePools.PUBLISHER_NOUNS) {
                for (String prefix : NamePools.PUBLISHER_PREFIXES) {
                    if (values.size() == count) {
                        break outer;
                    }
                    values.add(suffix.isEmpty() ? prefix + " " + noun : prefix + " " + noun + " " + suffix);
                }
            }
        }
        for (int i = values.size(); i < count; i++) {
            values.add("Independent Press " + (i + 1));
        }
        return values;
    }

    private static List<String> brands() {
        List<String> values = new ArrayList<>();
        for (String a : NamePools.BRAND_PARTS_A) {
            for (String b : NamePools.BRAND_PARTS_B) {
                values.add(a + b);
            }
        }
        return values;
    }

    // ------------------------------------------------------------------ attributes

    private static List<Template> globalTemplates() {
        return List.of(
                dict("Brand", false, "Brands"),
                dict("Color", false, "Colors"),
                dict("Secondary colors", true, "Colors"),
                dict("Materials", true, "Materials"),
                dict("Country of origin", false, "Countries"),
                number("Weight (kg)", 0.05, 40, 2),
                number("Warranty (months)", 0, 60, 0),
                bool("Eco certified"),
                bool("Gift wrap available"),
                text("Marketing description", false),
                text("Keywords", true),
                number("Width (cm)", 1, 250, 1),
                number("Height (cm)", 1, 250, 1),
                number("Depth (cm)", 1, 250, 1),
                dict("Age group", false, "Age groups"));
    }

    private static List<List<Template>> domainTemplates() {
        return List.of(
                List.of(text("Author", true), dict("Publisher", false, "Publishers"),
                        dict("Language", false, "Languages"), dict("Format", false, "Book formats"),
                        dict("Genres", true, "Genres"), number("Page count", 20, 1500, 0),
                        number("Publication year", 1900, 2026, 0), text("Edition", false), bool("Illustrated"),
                        text("Translator", true), text("Series", false), text("Original title", false)),
                List.of(number("Screen size (in)", 1, 85, 1), number("Battery capacity (mAh)", 100, 30000, 0),
                        bool("Wireless"), text("Bluetooth version", false), number("Power (W)", 1, 3000, 0),
                        number("Storage (GB)", 8, 8192, 0), number("RAM (GB)", 1, 128, 0),
                        dict("Energy class", false, "Energy classes"), text("Connectivity", true),
                        text("Model number", false), text("Resolution", false), bool("Water resistant")),
                List.of(number("Capacity (l)", 0.1, 500, 1), bool("Dishwasher safe"), bool("Assembly required"),
                        text("Suitable rooms", true), text("Care instructions", false), number("Set size", 1, 48, 0),
                        text("Style", false), number("Max temperature (C)", 40, 300, 0)),
                List.of(dict("Recommended age", false, "Age groups"), number("Number of pieces", 1, 5000, 0),
                        bool("Batteries required"), number("Minimum players", 1, 4, 0),
                        number("Maximum players", 2, 12, 0), number("Play time (min)", 5, 240, 0),
                        text("Educational focus", true)),
                List.of(dict("Size", false, "Sizes"), text("Target group", false), bool("Waterproof"),
                        number("Max load (kg)", 1, 300, 1), text("Seasons", true), text("Sport", false)),
                List.of(dict("Clothing size", false, "Sizes"), text("Fit", false), text("Collection", false),
                        text("Pattern", false), text("Sleeve length", false), bool("Machine washable")),
                List.of(number("Volume (ml)", 5, 1000, 0), text("Skin types", true), bool("Vegan"),
                        text("Fragrance notes", true), number("SPF", 6, 50, 0), text("Ingredients", false)),
                List.of(number("Net weight (g)", 10, 5000, 0), bool("Organic"), text("Allergens", true),
                        number("Shelf life (days)", 7, 1095, 0), number("Energy (kcal/100g)", 0, 900, 0),
                        text("Storage conditions", false)),
                List.of(text("Vehicle compatibility", true), number("Voltage (V)", 6, 48, 0),
                        text("Part number", false), bool("Universal fit")),
                List.of(number("Sheet count", 10, 2500, 0), text("Paper size", false),
                        dict("Ink color", false, "Colors"), bool("Refillable"),
                        number("Recycled content (%)", 0, 100, 0)));
    }

    private static final List<String> VARIANT_QUALIFIERS = List.of("Packaging", "Secondary", "Supplier",
            "Recommended", "Maximum", "Minimum", "Nominal", "Accessory", "Replacement", "Retail", "Regional", "Legacy");

    /** Global attributes come first (index 0..globals-1), then attributes tagged with their root domain. */
    private List<Attr> insertAttributes(Connection connection, DatasetProfile profile,
                                        Map<String, Dict> dictionaries) throws SQLException {
        List<Template> globals = globalTemplates();
        List<List<Template>> domains = domainTemplates();
        List<Template> all = new ArrayList<>(globals);
        domains.forEach(all::addAll);

        List<Template> selected = new ArrayList<>(all.subList(0, Math.min(all.size(), profile.attributes)));
        outer:
        for (String qualifier : VARIANT_QUALIFIERS) {
            for (Template base : all) {
                if (selected.size() >= profile.attributes) {
                    break outer;
                }
                if (base.name().toLowerCase(Locale.ROOT).contains(qualifier.toLowerCase(Locale.ROOT))) {
                    continue;
                }
                String name = qualifier + " " + base.name().toLowerCase(Locale.ROOT);
                selected.add(new Template(name, base.type(), base.multi(), base.dictionary(), base.min(), base.max(),
                        base.scale()));
            }
        }

        List<Attr> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO attribute (id, code, name, type, multi_valued, dictionary_id) VALUES (?, ?, ?, ?, ?, ?)")) {
            long id = 1;
            for (Template t : selected) {
                Dict dict = t.dictionary() == null ? null : dictionaries.get(t.dictionary());
                String code = t.name().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_")
                        .replaceAll("^_|_$", "");
                ps.setLong(1, id);
                ps.setString(2, code);
                ps.setString(3, t.name());
                ps.setString(4, t.type().name());
                ps.setBoolean(5, t.multi());
                if (dict == null) {
                    ps.setNull(6, java.sql.Types.BIGINT);
                } else {
                    ps.setLong(6, dict.id());
                }
                ps.addBatch();
                result.add(new Attr(id++, code, t, dict));
            }
            ps.executeBatch();
        }
        return result;
    }

    /** Maps attributes to the root domain they belong to; -1 for global attributes. */
    private static int domainOf(Attr attr) {
        String base = attr.template().name();
        for (String qualifier : VARIANT_QUALIFIERS) {
            String prefix = qualifier + " ";
            if (base.startsWith(prefix)) {
                base = base.substring(prefix.length());
                break;
            }
        }
        for (Template t : globalTemplates()) {
            if (t.name().equalsIgnoreCase(base)) {
                return -1;
            }
        }
        List<List<Template>> domains = domainTemplates();
        for (int d = 0; d < domains.size(); d++) {
            for (Template t : domains.get(d)) {
                if (t.name().equalsIgnoreCase(base)) {
                    return d;
                }
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------ categories

    private List<Cat> buildCategoryTree(DatasetProfile profile, Random random) {
        int rootCount = NamePools.ROOTS.size();
        List<Cat> all = new ArrayList<>();
        List<List<Cat>> expandable = new ArrayList<>();
        long id = 1;
        for (int r = 0; r < rootCount; r++) {
            Cat root = new Cat(id++, NamePools.ROOTS.get(r).name(), null, r);
            all.add(root);
            expandable.add(new ArrayList<>(List.of(root)));
        }
        // Guarantee one path with the maximum depth (6 levels) so deep hierarchies are always exercised.
        Cat deepest = all.getFirst();
        while (deepest.depth < MAX_DEPTH && all.size() < profile.categories) {
            deepest = addChild(deepest, id++, all, expandable.get(deepest.root));
        }
        for (int r = 0; r < rootCount; r++) {
            while (all.get(r).children.size() < 3 && all.size() < profile.categories) {
                addChild(all.get(r), id++, all, expandable.get(r));
            }
        }
        // Roots get uneven shares of the tree; inside a root, a uniform choice among expandable nodes yields a
        // random recursive tree with uneven fan-out and varied depth.
        double[] rootWeights = zipfWeights(rootCount, 0.7);
        List<Integer> rootOrder = new ArrayList<>();
        for (int r = 0; r < rootCount; r++) {
            rootOrder.add(r);
        }
        Collections.shuffle(rootOrder, random);
        while (all.size() < profile.categories) {
            List<Cat> candidates = expandable.get(rootOrder.get(sample(rootWeights, random)));
            Cat parent = candidates.get(random.nextInt(candidates.size()));
            addChild(parent, id++, all, candidates);
        }
        return all;
    }

    private static Cat addChild(Cat parent, long id, List<Cat> all, List<Cat> expandable) {
        String name;
        int n = parent.children.size();
        if (parent.depth == 0) {
            List<String> subs = NamePools.ROOTS.get(parent.root).subcategories();
            name = n < subs.size() ? subs.get(n) : subs.get(n % subs.size()) + " " + (n / subs.size() + 1);
        } else {
            List<String> q = NamePools.QUALIFIERS;
            String qualifier = q.get((n + parent.depth * 7) % q.size());
            name = qualifier + " " + parent.baseName().toLowerCase(Locale.ROOT)
                    + (n >= q.size() ? " " + (n / q.size() + 1) : "");
        }
        Cat child = new Cat(id, name, parent, parent.root);
        parent.children.add(child);
        all.add(child);
        if (child.depth < MAX_DEPTH) {
            expandable.add(child);
        }
        return child;
    }

    private void assignAttributes(List<Cat> categories, List<Attr> attributes, Random random) {
        List<Attr> globals = attributes.stream().filter(a -> domainOf(a) < 0).toList();
        Map<Integer, List<Attr>> byDomain = new LinkedHashMap<>();
        for (Attr a : attributes) {
            int d = domainOf(a);
            if (d >= 0) {
                byDomain.computeIfAbsent(d, k -> new ArrayList<>()).add(a);
            }
        }
        Map<String, Attr> byName = new LinkedHashMap<>();
        attributes.forEach(a -> byName.put(a.template().name(), a));

        for (Cat cat : categories) {
            Map<Long, Assignment> inherited = new LinkedHashMap<>();
            if (cat.parent != null) {
                cat.parent.effective.forEach(a -> inherited.put(a.attr().id(), a));
            }
            List<Attr> pool = new ArrayList<>(byDomain.getOrDefault(cat.root, List.of()));
            pool.addAll(globals);
            pool.removeIf(a -> inherited.containsKey(a.id()));
            Collections.shuffle(pool, random);

            if (cat.depth == 0) {
                if (cat.root == 0) {
                    for (String name : List.of("Author", "Publisher", "Language")) {
                        Attr a = byName.get(name);
                        if (a != null && pool.remove(a)) {
                            cat.own.add(new Assignment(a, true));
                        }
                    }
                } else if (byName.containsKey("Brand") && pool.remove(byName.get("Brand"))) {
                    cat.own.add(new Assignment(byName.get("Brand"), true));
                }
            }
            int count = switch (cat.depth) {
                case 0 -> 8;
                case 1 -> 4 + random.nextInt(2);
                default -> 2 + random.nextInt(2);
            };
            double requiredProbability = cat.depth == 0 ? 0.45 : cat.depth == 1 ? 0.35 : 0.25;
            while (cat.own.size() < count && !pool.isEmpty()) {
                cat.own.add(new Assignment(pool.removeLast(), random.nextDouble() < requiredProbability));
            }
            // Occasionally a descendant makes an inherited optional attribute required (inheritance policy demo).
            if (cat.parent != null && random.nextDouble() < 0.08) {
                inherited.values().stream().filter(a -> !a.required()).findFirst()
                        .ifPresent(a -> cat.own.add(new Assignment(a.attr(), true)));
            }
            Map<Long, Assignment> effective = new LinkedHashMap<>(inherited);
            for (Assignment a : cat.own) {
                effective.merge(a.attr().id(), a,
                        (x, y) -> new Assignment(x.attr(), x.required() || y.required()));
            }
            cat.effective = List.copyOf(effective.values());
        }
    }

    private void insertCategories(Connection connection, List<Cat> categories) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO category (id, name, parent_id) VALUES (?, ?, ?)")) {
            for (Cat c : categories) {
                ps.setLong(1, c.id);
                ps.setString(2, c.name);
                if (c.parent == null) {
                    ps.setNull(3, java.sql.Types.BIGINT);
                } else {
                    ps.setLong(3, c.parent.id);
                }
                ps.addBatch();
            }
            ps.executeBatch();
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO category_attribute (category_id, attribute_id, required) VALUES (?, ?, ?)")) {
            for (Cat c : categories) {
                for (Assignment a : c.own) {
                    ps.setLong(1, c.id);
                    ps.setLong(2, a.attr().id());
                    ps.setBoolean(3, a.required());
                    ps.addBatch();
                }
            }
            ps.executeBatch();
        }
    }

    // ------------------------------------------------------------------ products

    private long insertProducts(Connection connection, CopyManager copy, DatasetProfile profile,
                                List<Cat> categories, Random random) throws SQLException {
        // Products mostly live in leaves; popularity is skewed (Zipf) so some categories are much larger.
        List<Cat> targets = new ArrayList<>(categories.stream().filter(c -> c.children.isEmpty()).toList());
        categories.stream().filter(c -> c.depth > 0 && !c.children.isEmpty() && random.nextDouble() < 0.3)
                .forEach(targets::add);
        Collections.shuffle(targets, random);
        double[] categoryWeights = zipfWeights(targets.size(), 0.8);

        StringBuilder productRows = new StringBuilder(PRODUCT_CHUNK * 120);
        StringBuilder valueRows = new StringBuilder(PRODUCT_CHUNK * 20 * 40);
        long values = 0;
        for (int i = 1; i <= profile.products; i++) {
            Cat category = targets.get(sample(categoryWeights, random));
            double statusRoll = random.nextDouble();
            boolean active = statusRoll < 0.7;
            boolean incomplete = !active && statusRoll < 0.85;

            OffsetDateTime updated = REFERENCE_TIME.minusSeconds((long) (random.nextDouble() * 730 * 86_400))
                    .atOffset(ZoneOffset.UTC);
            OffsetDateTime created = updated.minusSeconds((long) (random.nextDouble() * 365 * 86_400));
            productRows.append(i).append('\t').append(ean(i)).append('\t')
                    .append(escape(productName(category, random))).append('\t').append(category.id).append('\t')
                    .append(active ? "ACTIVE" : "DRAFT").append('\t').append(COPY_TIMESTAMP.format(created))
                    .append('\t').append(COPY_TIMESTAMP.format(updated)).append("\t0\n");

            List<Assignment> required = category.effective.stream().filter(Assignment::required).toList();
            Assignment dropped = incomplete && !required.isEmpty()
                    ? required.get(random.nextInt(required.size())) : null;
            for (Assignment a : category.effective) {
                boolean fill = a.required()
                        ? a != dropped
                        : random.nextDouble() < profile.optionalFillRate;
                if (fill) {
                    values += appendValues(valueRows, i, a.attr(), random);
                }
            }

            if (i % PRODUCT_CHUNK == 0 || i == profile.products) {
                copyIn(copy, "COPY product (id, ean, name, category_id, status, created_at, updated_at, version) "
                        + "FROM STDIN", productRows);
                copyIn(copy, "COPY product_attribute_value (product_id, attribute_id, text_value, number_value, "
                        + "boolean_value, dictionary_value_id) FROM STDIN", valueRows);
                connection.commit();
                productRows.setLength(0);
                valueRows.setLength(0);
                if (i % (PRODUCT_CHUNK * 5) == 0 || i == profile.products) {
                    log.info("Generated {} / {} products ({} values)", i, profile.products, values);
                }
            }
        }
        return values;
    }

    private int appendValues(StringBuilder rows, long productId, Attr attr, Random random) {
        Template t = attr.template();
        int count = t.multi() ? 1 + random.nextInt(3) : 1;
        Set<String> seen = new HashSet<>();
        int written = 0;
        for (int k = 0; k < count; k++) {
            String text = "\\N";
            String number = "\\N";
            String bool = "\\N";
            String dictionaryValue = "\\N";
            String key;
            switch (t.type()) {
                case TEXT -> {
                    text = escape(textValue(attr, random));
                    key = text;
                }
                case NUMBER -> {
                    number = BigDecimal.valueOf(t.min() + random.nextDouble() * (t.max() - t.min()))
                            .setScale(t.scale(), RoundingMode.HALF_UP).toPlainString();
                    key = number;
                }
                case BOOLEAN -> {
                    bool = random.nextBoolean() ? "t" : "f";
                    key = bool;
                }
                case DICTIONARY -> {
                    Dict d = attr.dict();
                    dictionaryValue = Long.toString(d.firstValueId() + sample(d.cumulativeWeights(), random));
                    key = dictionaryValue;
                }
                default -> throw new IllegalStateException();
            }
            if (!seen.add(key)) {
                continue;
            }
            rows.append(productId).append('\t').append(attr.id()).append('\t').append(text).append('\t')
                    .append(number).append('\t').append(bool).append('\t').append(dictionaryValue).append('\n');
            written++;
        }
        return written;
    }

    private static String textValue(Attr attr, Random random) {
        String code = attr.code();
        if (code.contains("author") || code.contains("translator")) {
            return pick(NamePools.FIRST_NAMES, random) + " " + pick(NamePools.LAST_NAMES, random);
        }
        if (code.contains("number") || code.contains("version") || code.contains("resolution")) {
            return (char) ('A' + random.nextInt(26)) + "" + (char) ('A' + random.nextInt(26)) + "-"
                    + (100 + random.nextInt(9900));
        }
        return pick(NamePools.ADJECTIVES, random) + " " + pick(NamePools.QUALIFIERS, random).toLowerCase(Locale.ROOT);
    }

    private static String productName(Cat category, Random random) {
        NamePools.Root root = NamePools.ROOTS.get(category.root);
        String noun = pick(root.productNouns(), random);
        if (category.root == 0) {
            return "The " + pick(NamePools.ADJECTIVES, random) + " " + noun
                    + (random.nextInt(4) == 0 ? " " + (2 + random.nextInt(6)) : "");
        }
        return pick(NamePools.BRAND_PARTS_A, random) + pick(NamePools.BRAND_PARTS_B, random) + " "
                + pick(NamePools.ADJECTIVES, random) + " " + noun + " " + (char) ('A' + random.nextInt(26))
                + (10 + random.nextInt(990));
    }

    /**
     * Unique, valid EANs: an EAN-8 for every 50th product, EAN-13 otherwise. Multiplying by a constant coprime to 10
     * is a bijection modulo 10^n, so payloads never collide while still spreading over all prefixes.
     */
    static String ean(long i) {
        String payload = i % 50 == 0
                ? String.format("%07d", ((i / 50) * 3_141_593L) % 10_000_000L)
                : String.format("%012d", (i * 618_033_988_749L) % 1_000_000_000_000L);
        return payload + checkDigit(payload);
    }

    static int checkDigit(String payload) {
        int sum = 0;
        for (int i = payload.length() - 1, weight = 3; i >= 0; i--, weight = 4 - weight) {
            sum += (payload.charAt(i) - '0') * weight;
        }
        return (10 - sum % 10) % 10;
    }

    // ------------------------------------------------------------------ helpers

    private static double[] zipfWeights(int n, double exponent) {
        double[] cumulative = new double[n];
        double total = 0;
        for (int i = 0; i < n; i++) {
            total += 1.0 / Math.pow(i + 1, exponent);
            cumulative[i] = total;
        }
        for (int i = 0; i < n; i++) {
            cumulative[i] /= total;
        }
        return cumulative;
    }

    private static int sample(double[] cumulative, Random random) {
        double r = random.nextDouble();
        int lo = 0;
        int hi = cumulative.length - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (cumulative[mid] < r) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    private static <T> T pick(List<T> list, Random random) {
        return list.get(random.nextInt(list.size()));
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r");
    }

    private static void copyIn(CopyManager copy, String sql, StringBuilder rows) throws SQLException {
        if (rows.isEmpty()) {
            return;
        }
        byte[] bytes = rows.toString().getBytes(StandardCharsets.UTF_8);
        CopyIn in = copy.copyIn(sql);
        try {
            in.writeToCopy(bytes, 0, bytes.length);
            in.endCopy();
        } finally {
            if (in.isActive()) {
                in.cancelCopy();
            }
        }
    }

    private void execute(String sql) {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException("Statement failed: " + sql, e);
        }
    }

    private static long count(Connection connection, String table) throws SQLException {
        return queryLong(connection, "SELECT count(*) FROM " + table);
    }

    private static long queryLong(Connection connection, String sql) throws SQLException {
        try (Statement s = connection.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static Template text(String name, boolean multi) {
        return new Template(name, AttributeType.TEXT, multi, null, 0, 0, 0);
    }

    private static Template number(String name, double min, double max, int scale) {
        return new Template(name, AttributeType.NUMBER, false, null, min, max, scale);
    }

    private static Template bool(String name) {
        return new Template(name, AttributeType.BOOLEAN, false, null, 0, 0, 0);
    }

    private static Template dict(String name, boolean multi, String dictionary) {
        return new Template(name, AttributeType.DICTIONARY, multi, dictionary, 0, 0, 0);
    }
}
