package com.example.bhpay.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class PayPalSandboxServiceTest {

    @Test
    void isConfigured_returnsFalseWhenCredentialsAreBlankOrMissing() {
        PayPalSandboxService emptyService = new PayPalSandboxService(
                "https://api-m.sandbox.paypal.com", "", "", "http://localhost:8080"
        );
        PayPalSandboxService whitespaceService = new PayPalSandboxService(
                "https://api-m.sandbox.paypal.com", "   ", null, "http://localhost:8080"
        );

        assertFalse(emptyService.isConfigured());
        assertFalse(whitespaceService.isConfigured());
    }

    @Test
    void isConfigured_returnsTrueWhenCredentialsAreProvided() {
        PayPalSandboxService configuredService = new PayPalSandboxService(
                "https://api-m.sandbox.paypal.com", "test-client-id", "test-client-secret", "http://localhost:8080"
        );

        assertTrue(configuredService.isConfigured());
    }

    @Test
    void createSandboxOrder_throwsClearExceptionWhenCredentialsAreMissing() {
        PayPalSandboxService service = new PayPalSandboxService(
                "https://api-m.sandbox.paypal.com", "", "", "http://localhost:8080"
        );

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                service.createSandboxOrder(
                        "BHP-TEST0001",
                        "idem-key-001",
                        new BigDecimal("16.11"),
                        "Test narudžba"
                )
        );

        assertTrue(ex.getMessage().contains("PAYPAL_CLIENT_ID"),
                "Poruka greške treba jasno ukazati da nedostaju PayPal Sandbox kredencijali");
    }

    @Test
    void captureSandboxOrder_throwsClearExceptionWhenCredentialsAreMissing() {
        PayPalSandboxService service = new PayPalSandboxService(
                "https://api-m.sandbox.paypal.com", "   ", null, "http://localhost:8080"
        );

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                service.captureSandboxOrder("4K082630TEST123", "idem-key-001")
        );

        assertTrue(ex.getMessage().contains("PAYPAL_CLIENT_SECRET"));
    }
}