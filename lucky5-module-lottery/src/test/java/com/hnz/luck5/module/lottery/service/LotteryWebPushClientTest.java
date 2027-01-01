package com.hnz.luck5.module.lottery.service;

import nl.martijndwars.webpush.Utils;
import org.bouncycastle.jce.interfaces.ECPrivateKey;
import org.bouncycastle.jce.interfaces.ECPublicKey;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.Security;
import java.security.spec.ECGenParameterSpec;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class LotteryWebPushClientTest {

    @Test
    void acceptsPlatformEndpointsAndRejectsRedirectInputs() {
        assertTrue(LotteryWebPushClient.isPushEndpoint("https://fcm.googleapis.com/fcm/send/abcdef0123456"));
        assertTrue(LotteryWebPushClient.isPushEndpoint("https://web.push.apple.com/abcdef0123456"));
        assertFalse(LotteryWebPushClient.isPushEndpoint("http://localhost/abcdef0123456"));
        assertFalse(LotteryWebPushClient.isPushEndpoint("https://127.0.0.1/abcdef0123456"));
        assertFalse(LotteryWebPushClient.isPushEndpoint("https://web.push.apple.com.example.com/abcdef0123456"));
        assertFalse(LotteryWebPushClient.isPushEndpoint("https://someone@web.push.apple.com/abcdef0123456"));
        assertFalse(LotteryWebPushClient.isPushEndpoint("https://fcm.googleapis.com/fcm/send/../../abcdef0123456"));
    }

    @Test
    void buildsStandardEncryptedVapidRequestWithoutContactingPushProvider() throws Exception {
        Security.addProvider(new BouncyCastleProvider());
        var generator = KeyPairGenerator.getInstance("ECDH", "BC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        var server = generator.generateKeyPair();
        var browser = generator.generateKeyPair();
        var encoder = Base64.getUrlEncoder().withoutPadding();
        var client = new LotteryWebPushClient(
                encoder.encodeToString(Utils.encode((ECPublicKey) server.getPublic())),
                encoder.encodeToString(Utils.encode((ECPrivateKey) server.getPrivate())),
                "https://push.example.com"
        );
        String endpoint = "https://fcm.googleapis.com/fcm/send/fixture-0123456";
        String key = encoder.encodeToString(Utils.encode((ECPublicKey) browser.getPublic()));
        String auth = encoder.encodeToString(new byte[16]);
        assertTrue(LotteryWebPushClient.hasSubscriptionKeys(key, auth));
        var request = client.prepare(endpoint, key, auth, "test draw".getBytes(StandardCharsets.UTF_8), 43);
        assertEquals(endpoint, request.uri().toString());
        assertEquals("POST", request.method());
        assertEquals("43", request.headers().firstValue("TTL").orElseThrow());
        assertEquals("aes128gcm", request.headers().firstValue("Content-Encoding").orElseThrow());
        assertTrue(request.headers().firstValue("Authorization").orElseThrow().startsWith("vapid "));
        assertTrue(request.bodyPublisher().orElseThrow().contentLength() > 9);
    }

    @Test
    void expiredAndUnscheduledDrawsDoNotTriggerAlerts() {
        var now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        assertTrue(remaining(now.minusSeconds(6)) > 0);
        assertEquals(0, remaining(now.minusMinutes(5)));
        assertEquals(0, remaining(now.plusMinutes(5)));
        assertEquals(0, remaining(null));
    }

    private static int remaining(LocalDateTime drawTime) {
        return LotteryDrawPushService.remainingSeconds(
                new LotteryDrawPushService.VerifiedDraw(1L, 1L, "20270101001", "12345", drawTime));
    }
}
