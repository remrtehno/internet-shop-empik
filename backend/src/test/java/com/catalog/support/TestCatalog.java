package com.catalog.support;

import java.util.concurrent.atomic.AtomicLong;

import org.springframework.boot.test.context.TestComponent;
import org.springframework.jdbc.core.JdbcTemplate;

/** Creates catalog metadata directly through JDBC (category/attribute administration has no API). */
@TestComponent
public class TestCatalog {

    private static final AtomicLong SEQUENCE = new AtomicLong(System.nanoTime() % 1_000_000L * 1000);

    private final JdbcTemplate jdbc;

    public TestCatalog(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long category(String name, Long parentId) {
        return jdbc.queryForObject("INSERT INTO category (name, parent_id) VALUES (?, ?) RETURNING id", Long.class,
                name, parentId);
    }

    public long dictionary(String name) {
        return jdbc.queryForObject("INSERT INTO dictionary (name) VALUES (?) RETURNING id", Long.class,
                name + " " + unique());
    }

    public long dictionaryValue(long dictionaryId, String value) {
        return jdbc.queryForObject("INSERT INTO dictionary_value (dictionary_id, value) VALUES (?, ?) RETURNING id",
                Long.class, dictionaryId, value);
    }

    public long textAttribute(String name, boolean multiValued) {
        return attribute(name, "TEXT", multiValued, null);
    }

    public long numberAttribute(String name) {
        return attribute(name, "NUMBER", false, null);
    }

    public long booleanAttribute(String name) {
        return attribute(name, "BOOLEAN", false, null);
    }

    public long dictionaryAttribute(String name, long dictionaryId, boolean multiValued) {
        return attribute(name, "DICTIONARY", multiValued, dictionaryId);
    }

    public long attribute(String name, String type, boolean multiValued, Long dictionaryId) {
        return jdbc.queryForObject("""
                INSERT INTO attribute (code, name, type, multi_valued, dictionary_id)
                VALUES (?, ?, ?, ?, ?) RETURNING id
                """, Long.class, "attr_" + unique(), name, type, multiValued, dictionaryId);
    }

    public void assign(long categoryId, long attributeId, boolean required) {
        jdbc.update("INSERT INTO category_attribute (category_id, attribute_id, required) VALUES (?, ?, ?)",
                categoryId, attributeId, required);
    }

    /** A unique, valid EAN-13 (GS1 check digit). */
    public String ean() {
        String payload = String.format("29%010d", unique() % 10_000_000_000L);
        int sum = 0;
        for (int i = 0; i < payload.length(); i++) {
            int digit = payload.charAt(payload.length() - 1 - i) - '0';
            sum += i % 2 == 0 ? digit * 3 : digit;
        }
        return payload + (10 - sum % 10) % 10;
    }

    public long unique() {
        return SEQUENCE.incrementAndGet();
    }
}
