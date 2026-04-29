package com.github.automeican.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CredentialCryptoServiceTests {

    @Test
    void encryptAndDecryptRoundTrip() {
        CredentialCryptoService service = new CredentialCryptoService("test-key-with-enough-entropy");

        String encrypted = service.encrypt("remember=abc");

        assertThat(encrypted).startsWith("enc:v1:");
        assertThat(encrypted).doesNotContain("remember=abc");
        assertThat(service.decrypt(encrypted)).isEqualTo("remember=abc");
    }

    @Test
    void decryptReturnsPlainTextForLegacyValues() {
        CredentialCryptoService service = new CredentialCryptoService("test-key-with-enough-entropy");

        assertThat(service.decrypt("remember=legacy")).isEqualTo("remember=legacy");
    }
}
