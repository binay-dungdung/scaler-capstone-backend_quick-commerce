package com.binaydungdung.quickcommerce.search.api;

/**
 * enabled: the app is set to use the search index. ready: this instance found the index built and searches use it.
 * index is the index the app writes, alias the name searches read. rebuilding: this instance is rebuilding it now.
 */
public record SearchIndexStatus(boolean enabled, boolean ready, String index, String alias, boolean rebuilding) {
}
