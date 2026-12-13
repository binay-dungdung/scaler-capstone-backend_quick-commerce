package com.binaydungdung.quickcommerce.search.services;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.ScriptSortType;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.query_dsl.Operator;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch._types.query_dsl.TextQueryType;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.elasticsearch.core.search.Hit;
import co.elastic.clients.elasticsearch.indices.update_aliases.Action;
import co.elastic.clients.json.JsonData;
import com.binaydungdung.quickcommerce.catalog.api.ProductChanged;
import com.binaydungdung.quickcommerce.inventory.api.InStockChanged;
import com.binaydungdung.quickcommerce.search.configs.SearchProperties;
import com.binaydungdung.quickcommerce.search.models.IndexedProduct;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The products index in Elasticsearch: one document per product, with the product's text and prices, and the stores
 * that have it in stock. Searches read through an alias, and writes go straight to the index of the current
 * {@link #VERSION}, so a new version can be built next to the old one while searches still read the old one.
 * <p>
 * Every write is a scripted upsert that keeps the version it was given and skips a write that is not newer: product
 * fields carry the product's version, and each store's stock carries that stock row's version. Events can arrive late,
 * twice, or after a rebuild already wrote a newer state, and the document still ends up with the newest of each. A
 * stock event for a product the index has not seen yet makes a document with no product fields; it is not active, so
 * no search finds it until the product event fills it in.
 */
public class ProductIndex {

    /** Goes up when the settings, mappings or synonyms change: the app then builds a new index and moves the alias. */
    public static final int VERSION = 1;

    /** Elasticsearch's default limit on from + size; deeper pages are not served. */
    public static final int MAX_RESULT_WINDOW = 10_000;

    static final String DEFINITION = "/search/products-index.json";
    static final String SYNONYMS = "/search/synonyms.txt";

    private static final int RETRIES_ON_CONFLICT = 5;

    private static final String WRITE_PRODUCT = """
            Object held = ctx._source.productVersion;
            if (held != null && ((Number) held).longValue() >= params.version) { ctx.op = 'noop'; return; }
            for (def field : params.product.entrySet()) { ctx._source[field.getKey()] = field.getValue(); }
            ctx._source.productVersion = params.version;""";

    private static final String WRITE_STOCK = """
            if (ctx._source.stockVersions == null) { ctx._source.stockVersions = new HashMap(); }
            Object held = ctx._source.stockVersions[params.storeId];
            if (held != null && ((Number) held).longValue() >= params.version) { ctx.op = 'noop'; return; }
            ctx._source.stockVersions[params.storeId] = params.version;
            if (ctx._source.inStockAt == null) { ctx._source.inStockAt = new ArrayList(); }
            ctx._source.inStockAt.removeIf(store -> store == params.storeId);
            if (params.inStock) { ctx._source.inStockAt.add(params.storeId); }""";

    private static final String IN_STOCK_FIRST = "doc['inStockAt'].contains(params.storeId) ? 1 : 0";

    private final ElasticsearchClient client;
    private final ObjectMapper json;
    private final String alias;
    private final String index;
    private final int shards;
    private final int replicas;
    private volatile boolean created;

    public ProductIndex(ElasticsearchClient client, ObjectMapper json, SearchProperties.Index properties) {
        this.client = client;
        this.json = json;
        this.alias = properties.name();
        this.index = properties.name() + "-v" + VERSION;
        this.shards = properties.shards();
        this.replicas = properties.replicas();
    }

    public String alias() {
        return alias;
    }

    public String index() {
        return index;
    }

    /** Creates this version's index unless it exists. Remembers once it does, so later calls cost nothing. */
    public void createIfMissing() throws IOException {
        if (created) {
            return;
        }
        if (!client.indices().exists(request -> request.index(index)).value()) {
            try {
                String definition = definition();
                client.indices().create(request -> request.index(index).withJson(new StringReader(definition)));
            } catch (ElasticsearchException e) {
                if (!"resource_already_exists_exception".equals(e.error().type())) {
                    throw e;
                }
            }
        }
        created = true;
    }

    /** True when the alias searches read points at this version's index. */
    public boolean aliasIsHere() throws IOException {
        if (!client.indices().existsAlias(request -> request.name(alias)).value()) {
            return false;
        }
        return client.indices().getAlias(request -> request.name(alias)).result().containsKey(index);
    }

    /** Points the alias at this version's index and away from every other, in one step. */
    public void moveAliasHere() throws IOException {
        List<String> others = client.indices().existsAlias(request -> request.name(alias)).value()
                ? client.indices().getAlias(request -> request.name(alias)).result().keySet().stream()
                        .filter(name -> !name.equals(index))
                        .toList()
                : List.of();
        List<Action> actions = new ArrayList<>();
        others.forEach(other -> actions.add(Action.of(action -> action.remove(remove -> remove.index(other)
                .alias(alias)))));
        actions.add(Action.of(action -> action.add(add -> add.index(index).alias(alias))));
        client.indices().updateAliases(request -> request.actions(actions));
    }

    public void write(ProductChanged product) throws IOException {
        write(List.of(product), List.of());
    }

    public void write(InStockChanged stock) throws IOException {
        write(List.of(), List.of(stock));
    }

    /** Writes the products, then the stock, in one bulk request; fails if any write failed. */
    public void write(List<ProductChanged> products, List<InStockChanged> stock) throws IOException {
        if (products.isEmpty() && stock.isEmpty()) {
            return;
        }
        BulkRequest.Builder bulk = new BulkRequest.Builder();
        for (ProductChanged product : products) {
            Map<String, JsonData> params = Map.of(
                    "version", JsonData.of(product.version()),
                    "product", JsonData.of(fields(product)));
            bulk.operations(operation -> operation.update(update -> update.index(index)
                    .id(product.productId().toString())
                    .retryOnConflict(RETRIES_ON_CONFLICT)
                    .action(action -> action.scriptedUpsert(true).upsert(Map.of())
                            .script(script -> script.source(WRITE_PRODUCT).params(params)))));
        }
        for (InStockChanged change : stock) {
            Map<String, JsonData> params = Map.of(
                    "storeId", JsonData.of(change.storeId().toString()),
                    "version", JsonData.of(change.version()),
                    "inStock", JsonData.of(change.inStock()));
            bulk.operations(operation -> operation.update(update -> update.index(index)
                    .id(change.productId().toString())
                    .retryOnConflict(RETRIES_ON_CONFLICT)
                    .action(action -> action.scriptedUpsert(true).upsert(Map.of())
                            .script(script -> script.source(WRITE_STOCK).params(params)))));
        }
        BulkResponse response = client.bulk(bulk.build());
        if (response.errors()) {
            List<String> failures = response.items().stream()
                    .filter(item -> item.error() != null)
                    .map(ProductIndex::describe)
                    .limit(5)
                    .toList();
            throw new IndexWriteException("The search index refused writes: " + String.join("; ", failures));
        }
    }

    /**
     * Active products matching every word of the text, allowing a typo or two in longer words, a synonym in place of
     * a word, or the start of a word. With a store, the products it has in stock come first; then the best matches,
     * then by name. Returns up to limit products from offset.
     */
    public List<IndexedProduct> search(String text, UUID storeId, int offset, int limit) throws IOException {
        Query query = Query.of(q -> q.bool(bool -> bool
                .filter(filter -> filter.term(term -> term.field("active").value(true)))
                .must(must -> must.bool(words -> words
                        .should(should -> should.match(match -> match.field("searchText").query(text)
                                .operator(Operator.And).fuzziness("AUTO").prefixLength(1)))
                        .should(should -> should.match(match -> match.field("searchText.starts").query(text)
                                .operator(Operator.And).boost(0.5f)))
                        .minimumShouldMatch("1")))
                .should(should -> should.matchPhrase(phrase -> phrase.field("name").query(text).boost(3f)))
                .should(should -> should.match(match -> match.field("name").query(text)
                        .operator(Operator.And).boost(2f)))
                .should(should -> should.match(match -> match.field("brand").query(text)))));
        return run(query, storeId, offset, limit);
    }

    /**
     * Active products whose words start with every word typed so far, for a search box. Names that start with the
     * text in order rank highest; a typo in a whole word is forgiven. With a store, its in-stock products come first.
     */
    public List<IndexedProduct> suggest(String text, UUID storeId, int limit) throws IOException {
        Query query = Query.of(q -> q.bool(bool -> bool
                .filter(filter -> filter.term(term -> term.field("active").value(true)))
                .must(must -> must.bool(words -> words
                        .should(should -> should.match(match -> match.field("searchText.starts").query(text)
                                .operator(Operator.And)))
                        .should(should -> should.match(match -> match.field("searchText").query(text)
                                .operator(Operator.And).fuzziness("AUTO").prefixLength(1)))
                        .minimumShouldMatch("1")))
                .should(should -> should.multiMatch(match -> match.query(text).type(TextQueryType.BoolPrefix)
                        .operator(Operator.And)
                        .fields("name.suggest", "name.suggest._2gram", "name.suggest._3gram")
                        .boost(2f)))));
        return run(query, storeId, 0, limit);
    }

    private List<IndexedProduct> run(Query query, UUID storeId, int offset, int limit) throws IOException {
        SearchRequest.Builder request = new SearchRequest.Builder()
                .index(alias)
                .query(query)
                .from(offset)
                .size(limit)
                .trackTotalHits(total -> total.enabled(false))
                .source(source -> source.filter(filter -> filter.includes(IndexedProduct.FIELDS)));
        if (storeId != null) {
            request.sort(sort -> sort.script(script -> script
                    .type(ScriptSortType.Number)
                    .order(SortOrder.Desc)
                    .script(s -> s.source(IN_STOCK_FIRST).params("storeId", JsonData.of(storeId.toString())))));
        }
        request.sort(sort -> sort.score(score -> score.order(SortOrder.Desc)))
                .sort(sort -> sort.field(field -> field.field("name.sort").order(SortOrder.Asc)))
                .sort(sort -> sort.field(field -> field.field("productId").order(SortOrder.Asc)));
        SearchResponse<IndexedProduct> response = client.search(request.build(), IndexedProduct.class);
        return response.hits().hits().stream().map(Hit::source).toList();
    }

    /** Fields of the document that come from the product; stock fields are left as they are. */
    private static Map<String, Object> fields(ProductChanged product) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("productId", product.productId().toString());
        fields.put("name", product.name());
        fields.put("brand", product.brand());
        fields.put("description", product.description());
        fields.put("packSize", product.packSize());
        fields.put("categoryId", product.categoryId().toString());
        fields.put("categoryName", product.categoryName());
        fields.put("parentCategoryId",
                product.parentCategoryId() == null ? null : product.parentCategoryId().toString());
        fields.put("parentCategoryName", product.parentCategoryName());
        fields.put("mrp", product.mrp().toPlainString());
        fields.put("price", product.price().toPlainString());
        fields.put("currency", product.currency());
        fields.put("maxPerOrder", product.maxPerOrder());
        fields.put("active", product.active());
        fields.put("createdAt", product.createdAt().toString());
        return fields;
    }

    /** The index settings and mappings from the resource file, with the synonyms, shards and replicas filled in. */
    String definition() throws IOException {
        ObjectNode definition;
        try (InputStream in = ProductIndex.class.getResourceAsStream(DEFINITION)) {
            definition = (ObjectNode) json.readTree(in);
        }
        ObjectNode settings = (ObjectNode) definition.get("settings");
        settings.put("number_of_shards", shards);
        settings.put("number_of_replicas", replicas);
        ObjectNode synonyms = (ObjectNode) settings.at("/analysis/filter/product_synonyms");
        ArrayNode list = synonyms.putArray("synonyms");
        synonyms().forEach(list::add);
        return json.writeValueAsString(definition);
    }

    /** Lines of the synonyms file, without comments and blank lines. */
    static List<String> synonyms() throws IOException {
        try (InputStream in = ProductIndex.class.getResourceAsStream(SYNONYMS)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .map(String::strip)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .collect(Collectors.toList());
        }
    }

    private static String describe(BulkResponseItem item) {
        return item.id() + ": " + item.error().type() + " " + item.error().reason();
    }

    /** Elasticsearch answered, but refused one or more writes, for example because the mapping rejected a value. */
    public static class IndexWriteException extends RuntimeException {

        public IndexWriteException(String message) {
            super(message);
        }
    }
}
