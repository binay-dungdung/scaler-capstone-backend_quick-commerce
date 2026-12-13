package com.binaydungdung.quickcommerce.shared.logging;

import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;

import java.util.Map;

/**
 * Hands the log context (the trace id, the caller's account id) of the thread that submits a task to the pool thread
 * that runs it, so the task's log lines can be found with the request that caused them. Without it, work moved to a
 * pool, such as sending an SMS, logs without a trace id. The pool thread's own context is put back afterwards.
 */
public class LogContextTaskDecorator implements TaskDecorator {

    @Override
    public Runnable decorate(Runnable task) {
        Map<String, String> submitted = MDC.getCopyOfContextMap();
        return () -> {
            Map<String, String> own = MDC.getCopyOfContextMap();
            setContext(submitted);
            try {
                task.run();
            } finally {
                setContext(own);
            }
        };
    }

    private static void setContext(Map<String, String> context) {
        if (context == null) {
            MDC.clear();
        } else {
            MDC.setContextMap(context);
        }
    }
}
