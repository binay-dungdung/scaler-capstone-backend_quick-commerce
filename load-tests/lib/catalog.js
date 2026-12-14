// The catalog the seed adds: two levels of categories and grocery products with Indian brands and prices, plus the
// words customers search for (with the typos and half-typed words real search boxes get).

export const CATALOG = [
    { name: 'Dairy, Bread and Eggs', subcategories: [
        { name: 'Milk', items: ['Toned Milk', 'Full Cream Milk', 'Double Toned Milk', 'Cow Milk', 'Lactose Free Milk'], brands: ['Amul', 'Nandini', 'Mother Dairy', 'Akshayakalpa'], packs: ['500 ml', '1 l'], price: [27, 72] },
        { name: 'Curd and Yogurt', items: ['Curd', 'Greek Yogurt', 'Mishti Doi', 'Probiotic Curd'], brands: ['Amul', 'Nandini', 'Epigamia', 'Milky Mist'], packs: ['200 g', '400 g'], price: [25, 90] },
        { name: 'Bread and Pav', items: ['Whole Wheat Bread', 'White Bread', 'Multigrain Bread', 'Pav'], brands: ['Britannia', 'Modern', 'English Oven'], packs: ['400 g', '6 pcs'], price: [35, 60] },
        { name: 'Eggs', items: ['Farm Eggs', 'Brown Eggs', 'Protein Eggs'], brands: ['Eggoz', 'Licious', 'Kegg'], packs: ['6 pcs', '12 pcs'], price: [55, 150] },
    ] },
    { name: 'Fruits and Vegetables', subcategories: [
        { name: 'Fresh Vegetables', items: ['Onion', 'Tomato', 'Potato', 'Green Chilli', 'Coriander', 'Carrot', 'Cucumber'], brands: ['Fresho'], packs: ['250 g', '500 g', '1 kg'], price: [12, 60] },
        { name: 'Fresh Fruits', items: ['Banana Robusta', 'Apple Shimla', 'Pomegranate', 'Papaya', 'Mango Alphonso', 'Grapes'], brands: ['Fresho'], packs: ['500 g', '1 kg', '4 pcs'], price: [40, 240] },
        { name: 'Herbs and Leafy', items: ['Spinach', 'Mint Leaves', 'Curry Leaves', 'Methi'], brands: ['Fresho'], packs: ['100 g', '250 g'], price: [10, 40] },
    ] },
    { name: 'Snacks and Drinks', subcategories: [
        { name: 'Chips and Namkeen', items: ['Salted Chips', 'Masala Chips', 'Aloo Bhujia', 'Moong Dal', 'Khatta Meetha'], brands: ['Lays', 'Haldirams', 'Bingo', 'Bikaji'], packs: ['52 g', '200 g', '400 g'], price: [20, 110] },
        { name: 'Biscuits', items: ['Marie Biscuits', 'Glucose Biscuits', 'Cream Biscuits', 'Digestive Biscuits'], brands: ['Britannia', 'Parle', 'Sunfeast', 'McVities'], packs: ['100 g', '250 g'], price: [10, 80] },
        { name: 'Cold Drinks and Juices', items: ['Cola', 'Lemon Soda', 'Mango Drink', 'Orange Juice', 'Coconut Water'], brands: ['Coca Cola', 'Maaza', 'Real', 'Paper Boat'], packs: ['250 ml', '750 ml', '1 l'], price: [20, 130] },
        { name: 'Tea and Coffee', items: ['Assam Tea', 'Green Tea', 'Filter Coffee', 'Instant Coffee'], brands: ['Tata Tea', 'Red Label', 'Bru', 'Nescafe'], packs: ['100 g', '250 g', '500 g'], price: [90, 480] },
    ] },
    { name: 'Atta, Rice and Dal', subcategories: [
        { name: 'Atta and Flours', items: ['Whole Wheat Atta', 'Multigrain Atta', 'Besan', 'Ragi Flour'], brands: ['Aashirvaad', 'Pillsbury', 'Fortune'], packs: ['1 kg', '5 kg'], price: [60, 320] },
        { name: 'Rice', items: ['Basmati Rice', 'Sona Masoori Rice', 'Brown Rice', 'Idli Rice'], brands: ['India Gate', 'Daawat', 'Fortune'], packs: ['1 kg', '5 kg'], price: [80, 650] },
        { name: 'Dals and Pulses', items: ['Toor Dal', 'Moong Dal', 'Chana Dal', 'Masoor Dal', 'Rajma'], brands: ['Tata Sampann', 'Fortune', 'Organic Tattva'], packs: ['500 g', '1 kg'], price: [70, 220] },
    ] },
    { name: 'Personal Care', subcategories: [
        { name: 'Bath and Body', items: ['Bathing Soap', 'Body Wash', 'Hand Wash'], brands: ['Dove', 'Lifebuoy', 'Pears', 'Dettol'], packs: ['100 g', '250 ml', '3 x 100 g'], price: [40, 260] },
        { name: 'Hair Care', items: ['Shampoo', 'Conditioner', 'Hair Oil'], brands: ['Dove', 'Clinic Plus', 'Parachute', 'Head and Shoulders'], packs: ['180 ml', '340 ml'], price: [90, 420] },
        { name: 'Oral Care', items: ['Toothpaste', 'Toothbrush', 'Mouthwash'], brands: ['Colgate', 'Sensodyne', 'Pepsodent', 'Listerine'], packs: ['150 g', '2 pcs', '250 ml'], price: [45, 240] },
    ] },
    { name: 'Home and Cleaning', subcategories: [
        { name: 'Detergents', items: ['Detergent Powder', 'Liquid Detergent', 'Detergent Bar'], brands: ['Surf Excel', 'Ariel', 'Tide', 'Rin'], packs: ['1 kg', '2 l', '4 x 150 g'], price: [40, 520] },
        { name: 'Dishwash', items: ['Dishwash Gel', 'Dishwash Bar', 'Scrub Pad'], brands: ['Vim', 'Pril', 'Scotch Brite'], packs: ['250 ml', '500 ml', '3 pcs'], price: [20, 180] },
        { name: 'Floor and Toilet', items: ['Floor Cleaner', 'Toilet Cleaner', 'Glass Cleaner'], brands: ['Lizol', 'Harpic', 'Colin'], packs: ['500 ml', '975 ml'], price: [90, 260] },
    ] },
];

// Products per subcategory: one per item, with brands and packs rotated, so names repeat words the way a real
// catalog does (many "Milk" products, many "Amul" products)
export function productsOf(subcategory) {
    return subcategory.items.flatMap((item, i) => [0, 1].map((variant) => {
        const brand = subcategory.brands[(i + variant) % subcategory.brands.length];
        const packSize = subcategory.packs[(i + variant) % subcategory.packs.length];
        const [low, high] = subcategory.price;
        const price = Math.round(low + ((high - low) * ((i * 7 + variant * 3) % 10)) / 10);
        const mrp = Math.round(price * (1 + ((i + variant) % 4) * 0.05));
        return {
            name: `${brand} ${item}`,
            brand,
            description: `${item} by ${brand}, ${packSize}.`,
            packSize,
            mrp: mrp.toFixed(2),
            price: price.toFixed(2),
            maxPerOrder: 5 + ((i + variant) % 6),
        };
    }));
}

// What customers type: whole words, brand names, typos (fuzzy matching) and half-typed words (suggestions)
export const SEARCH_TERMS = [
    'milk', 'amul milk', 'curd', 'bread', 'eggs', 'onion', 'tomato', 'potato', 'banana', 'apple', 'chips', 'lays',
    'biscuits', 'parle', 'cola', 'juice', 'tea', 'coffee', 'atta', 'basmati rice', 'toor dal', 'soap', 'shampoo',
    'toothpaste', 'detergent', 'surf excel', 'dishwash', 'harpic', 'paneer', 'butter',
    'mlik', 'bred', 'tomatoe', 'shampo', 'detergant', 'biscut', 'cofee',
];

export const SUGGEST_PREFIXES = ['mi', 'am', 'bre', 'to', 'ch', 'bi', 'co', 'sh', 'de', 'ri', 'da', 'so', 'ba', 'on'];
