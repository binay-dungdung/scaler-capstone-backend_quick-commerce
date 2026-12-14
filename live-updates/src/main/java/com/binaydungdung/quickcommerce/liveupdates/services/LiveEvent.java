package com.binaydungdung.quickcommerce.liveupdates.services;

/**
 * One message on a stream: the SSE event name, its id (null for none) and the data, written as JSON. A client sends
 * the last id it saw as Last-Event-ID when it reconnects.
 */
public record LiveEvent(String name, String id, Object data) {
}
