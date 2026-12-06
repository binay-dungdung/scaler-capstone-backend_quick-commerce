package com.binaydungdung.quickcommerce.payment.web;

import com.binaydungdung.quickcommerce.payment.api.GatewayEventOutcome;

/** What every gateway's webhook answers with 200. */
public record WebhookResponse(GatewayEventOutcome outcome) {
}