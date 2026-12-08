package com.catalog.infrastructure.generator;

import java.util.List;

/** Word lists for plausible-looking generated catalog data. */
final class NamePools {

    private NamePools() {
    }

    record Root(String name, List<String> subcategories, List<String> productNouns) {
    }

    static final List<Root> ROOTS = List.of(
            new Root("Books", List.of("Fiction", "Non-fiction", "Children", "Comics", "Science", "History", "Cooking",
                    "Travel", "Biography", "Poetry", "Fantasy", "Crime", "Romance", "Self-help", "Art"),
                    List.of("Chronicle", "Journey", "Secret", "Garden", "River", "Empire", "Shadow", "Letters",
                            "Kingdom", "Voyage", "Memoir", "Atlas", "Promise", "Harbor", "Legacy")),
            new Root("Electronics", List.of("Audio", "Computers", "Phones", "Cameras", "Gaming", "Wearables", "TV",
                    "Networking", "Storage", "Accessories", "Drones", "Smart home"),
                    List.of("Headphones", "Speaker", "Laptop", "Monitor", "Router", "Camera", "Tablet", "Charger",
                            "Keyboard", "Mouse", "Smartwatch", "Drive", "Projector")),
            new Root("Home & Garden", List.of("Kitchen", "Furniture", "Lighting", "Bedding", "Bath", "Garden tools",
                    "Decor", "Storage", "Cleaning", "Outdoor living"),
                    List.of("Lamp", "Chair", "Table", "Pan", "Knife set", "Pillow", "Rug", "Vase", "Shelf", "Hose",
                            "Planter", "Towel")),
            new Root("Toys & Games", List.of("Board games", "Puzzles", "Building sets", "Dolls", "Outdoor toys",
                    "Educational", "Plush", "Model kits", "Card games"),
                    List.of("Puzzle", "Robot", "Train set", "Doll", "Blocks", "Kite", "Board game", "Plush bear",
                            "Race car", "Card deck")),
            new Root("Sports & Outdoors", List.of("Cycling", "Running", "Camping", "Fitness", "Water sports",
                    "Winter sports", "Team sports", "Climbing", "Fishing"),
                    List.of("Tent", "Backpack", "Bike helmet", "Yoga mat", "Dumbbell", "Ski goggles", "Ball",
                            "Running shoe", "Sleeping bag", "Rod")),
            new Root("Fashion", List.of("Women", "Men", "Kids", "Shoes", "Bags", "Jewelry", "Watches",
                    "Accessories", "Sportswear"),
                    List.of("Jacket", "Sneaker", "Dress", "Shirt", "Scarf", "Handbag", "Belt", "Ring", "Watch",
                            "Hoodie")),
            new Root("Beauty & Health", List.of("Skincare", "Hair care", "Make-up", "Fragrance", "Vitamins",
                    "Personal care", "Oral care"),
                    List.of("Serum", "Shampoo", "Lipstick", "Perfume", "Cream", "Toothbrush", "Supplement",
                            "Face mask")),
            new Root("Grocery", List.of("Beverages", "Snacks", "Pantry", "Breakfast", "Organic", "Coffee & tea",
                    "International"),
                    List.of("Coffee", "Tea", "Pasta", "Olive oil", "Granola", "Chocolate", "Juice", "Rice", "Spice mix")),
            new Root("Automotive", List.of("Car care", "Interior", "Tools", "Electronics", "Tires", "Parts"),
                    List.of("Wax", "Seat cover", "Jump starter", "Dash cam", "Floor mat", "Wiper blade", "Tire gauge")),
            new Root("Office Supplies", List.of("Paper", "Writing", "Desk organization", "Printing", "Furniture",
                    "Presentation"),
                    List.of("Notebook", "Pen set", "Stapler", "Folder", "Desk lamp", "Label maker", "Whiteboard")));

    static final List<String> QUALIFIERS = List.of("Premium", "Classic", "Compact", "Professional", "Kids",
            "Eco", "Travel", "Deluxe", "Essentials", "Vintage", "Smart", "Outdoor", "Indoor", "Mini", "Family",
            "Limited", "Wireless", "Heavy duty", "Starter", "Advanced");

    static final List<String> ADJECTIVES = List.of("Silent", "Golden", "Rapid", "Bright", "Hidden", "Northern",
            "Urban", "Classic", "Crimson", "Gentle", "Bold", "Ancient", "Modern", "Lucky", "Electric", "Velvet",
            "Wild", "Silver", "Brave", "Quiet", "Harry", "Royal", "Little", "Grand", "Misty");

    static final List<String> FIRST_NAMES = List.of("Anna", "James", "Maria", "Oliver", "Sofia", "Lucas", "Emma",
            "Noah", "Mia", "Leo", "Clara", "Hugo", "Ivy", "Felix", "Nora", "Arthur", "Agatha", "Jules", "Iris", "Max");

    static final List<String> LAST_NAMES = List.of("Smith", "Novak", "Garcia", "Muller", "Rossi", "Dubois",
            "Kowalski", "Andersen", "Silva", "Brown", "Ivanova", "Christie", "Doyle", "Verne", "Lindgren", "Okafor",
            "Tanaka", "Murphy", "Costa", "Weber");

    /** Publisher dictionary is composed from these to reach 50,000 unique values. */
    static final List<String> PUBLISHER_PREFIXES = List.of("Penguin", "Harbor", "Atlas", "Blue", "Red", "North",
            "Silver", "Oak", "Lantern", "Summit", "River", "Stone", "Maple", "Crown", "Falcon", "Willow", "Iron",
            "Golden", "Pioneer", "Meridian", "Beacon", "Cedar", "Orchid", "Granite", "Horizon", "Ivory", "Juniper",
            "Kestrel", "Lotus", "Monarch", "Nimbus", "Opal", "Pebble", "Quartz", "Raven", "Sable", "Thistle",
            "Umber", "Vale", "Wren", "Yarrow", "Zephyr", "Amber", "Birch", "Cobalt", "Dune", "Ember", "Fern",
            "Glacier", "Hazel");
    static final List<String> PUBLISHER_NOUNS = List.of("House", "Press", "Books", "Publishing", "Editions",
            "Media", "Library", "Studio", "Print", "Works", "Group", "Collective", "Imprint", "Pages", "Ink",
            "Folio", "Quill", "Script", "Letters", "Archive", "Review", "Journal", "Gazette", "Tales", "Verse",
            "Chapter", "Story", "Novel", "Reader", "Scribe", "Atelier", "Guild", "Society", "Circle", "Bureau",
            "Company", "Partners", "Brothers", "& Sons", "Classics");
    static final List<String> PUBLISHER_SUFFIXES = List.of("", "International", "UK", "USA", "Europe", "Nordic",
            "Iberia", "Benelux", "Asia", "Pacific", "Canada", "Ireland", "Digital", "Academic", "Junior", "Audio",
            "Kids", "Premium", "Select", "Global", "East", "West", "Central", "South", "North America");

    static final List<String> LANGUAGES = List.of("English", "German", "French", "Spanish", "Italian", "Polish",
            "Dutch", "Swedish", "Norwegian", "Danish", "Finnish", "Czech", "Portuguese", "Greek", "Turkish",
            "Japanese", "Chinese", "Korean", "Arabic", "Hindi", "Russian", "Ukrainian", "Hungarian", "Romanian");
    static final List<String> COUNTRIES = List.of("Germany", "France", "Spain", "Italy", "Poland", "Netherlands",
            "Sweden", "Norway", "Denmark", "Finland", "Czechia", "Portugal", "Greece", "Turkey", "Japan", "China",
            "South Korea", "India", "Vietnam", "United States", "Canada", "Mexico", "Brazil", "United Kingdom",
            "Ireland", "Austria", "Switzerland", "Belgium", "Taiwan", "Thailand");
    static final List<String> COLORS = List.of("Black", "White", "Grey", "Red", "Blue", "Green", "Yellow",
            "Orange", "Purple", "Pink", "Brown", "Beige", "Navy", "Teal", "Silver", "Gold", "Olive", "Burgundy",
            "Turquoise", "Ivory");
    static final List<String> MATERIALS = List.of("Cotton", "Polyester", "Wool", "Leather", "Steel", "Aluminium",
            "Wood", "Bamboo", "Glass", "Ceramic", "Plastic", "Silicone", "Linen", "Recycled plastic", "Paper");
    static final List<String> FORMATS = List.of("Hardcover", "Paperback", "E-book", "Audiobook", "Board book",
            "Spiral-bound", "Large print");
    static final List<String> GENRES = List.of("Thriller", "Mystery", "Fantasy", "Science fiction", "Romance",
            "Historical", "Horror", "Biography", "Poetry", "Humor", "Adventure", "Classics", "Young adult",
            "Graphic novel", "Self-help", "Travel", "Cooking", "Philosophy", "Psychology", "Business");
    static final List<String> SIZES = List.of("XXS", "XS", "S", "M", "L", "XL", "XXL", "3XL", "One size");
    static final List<String> ENERGY_CLASSES = List.of("A", "B", "C", "D", "E", "F", "G");
    static final List<String> AGE_GROUPS = List.of("0-2 years", "3-5 years", "6-8 years", "9-12 years", "Teen",
            "Adult", "All ages");

    static final List<String> BRAND_PARTS_A = List.of("Nord", "Vita", "Lumo", "Terra", "Aero", "Brio", "Calla",
            "Dura", "Enzo", "Flux", "Gala", "Hexa", "Iko", "Juno", "Kora", "Lyra", "Mondo", "Nova", "Orbi", "Pulse");
    static final List<String> BRAND_PARTS_B = List.of("tek", "line", "craft", "wave", "works", "labs", "form",
            "mark", "home", "gear", "fit", "go", "pro", "max", "ware");
}
