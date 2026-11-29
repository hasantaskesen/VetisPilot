package com.vetispilot.channel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import org.junit.jupiter.api.Test;

/** The signature changes as soon as one character of key, timestamp or body changes (rule R5). */
class HmacSignerTest {

    private static final String KEY = "htgo-test-key-that-is-long-enough-123";
    private static final String BODY = "{\"orderNo\":\"HT-1\",\"branchId\":2,\"items\":[{\"sku\":\"DRY-001\",\"quantity\":2}]}";

    @Test
    void sameInputGivesTheSameSignature() {
        String sig = HmacSigner.sign(KEY, "1764435600", BODY);
        assertThat(sig).hasSize(64).matches("[0-9a-f]+");
        assertThat(HmacSigner.matches(KEY, "1764435600", BODY, sig)).isTrue();
        assertThat(HmacSigner.matches(KEY, "1764435600", BODY, sig.toUpperCase(Locale.ROOT))).isTrue();
    }

    @Test
    void changedQuantityBreaksTheSignature() {
        String sig = HmacSigner.sign(KEY, "1764435600", BODY);
        assertThat(HmacSigner.matches(KEY, "1764435600", BODY.replace("\"quantity\":2", "\"quantity\":20"), sig)).isFalse();
    }

    @Test
    void otherTimestampOrOtherKeyBreaksTheSignature() {
        String sig = HmacSigner.sign(KEY, "1764435600", BODY);
        assertThat(HmacSigner.matches(KEY, "1764435601", BODY, sig)).isFalse();
        assertThat(HmacSigner.matches("another-key-that-is-long-enough-456", "1764435600", BODY, sig)).isFalse();
    }

    @Test
    void missingSignatureNeverMatches() {
        assertThat(HmacSigner.matches(KEY, "1764435600", BODY, null)).isFalse();
        assertThat(HmacSigner.matches(KEY, null, BODY, "abc")).isFalse();
    }
}
