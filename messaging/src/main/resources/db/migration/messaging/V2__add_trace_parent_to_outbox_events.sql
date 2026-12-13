-- The W3C traceparent of the request or job that wrote the event, so the relay sends the event in that trace and
-- its consumers' logs carry the same trace id. Null for events written outside any trace.
ALTER TABLE outbox_events ADD COLUMN trace_parent VARCHAR(55);
