package com.binaydungdung.quickcommerce.search.api;

/** Looks after the search index: says how it is, and rebuilds it from the catalog and inventory on request. */
public interface SearchIndexService {

    SearchIndexStatus status();

    /**
     * Starts writing every product and every store's stock into the index again, in the background, then points
     * searches at it. Events keep updating the index meanwhile; versions keep the newer of the two. Used after the
     * index lost data, or after events went to the dead-letter topic.
     */
    RebuildStart startRebuild();
}
