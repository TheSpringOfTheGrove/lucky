package com.hnz.luck5.module.lottery.service;

import nl.martijndwars.webpush.Encoding;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.PushService;
import org.apache.http.util.EntityUtils;
import org.jose4j.lang.JoseException;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.security.Security;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;

@Component
class LotteryWebPushClient {

    private final String publicKey;
    private final PushService pushService;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    LotteryWebPushClient(@Value("${LOTTERY_PUSH_VAPID_PUBLIC_KEY:}") String publicKey,
                         @Value("${LOTTERY_PUSH_VAPID_PRIVATE_KEY:}") String privateKey,
                         @Value("${LOTTERY_PUSH_VAPID_SUBJECT:}") String subject) throws GeneralSecurityException {
        this.publicKey = publicKey;
        if (publicKey.isBlank() && privateKey.isBlank() && subject.isBlank()) {
            pushService = null;
        } else {
            if (publicKey.isBlank() || privateKey.isBlank() || subject.isBlank()) {
                throw new IllegalArgumentException("Web Push requires a VAPID public key, private key and subject");
            }
            Security.addProvider(new BouncyCastleProvider());
            pushService = new PushService(publicKey, privateKey, subject);
        }
    }

    String publicKey() {
        return pushService == null ? "" : publicKey;
    }

    static boolean isPushEndpoint(String endpoint) {
        try {
            URI url = URI.create(endpoint);
            if (!"https".equals(url.getScheme()) || url.getHost() == null || url.getUserInfo() != null
                    || url.getPort() != -1 || url.getFragment() != null || url.getRawQuery() != null) {
                return false;
            }
            String host = url.getHost().toLowerCase(Locale.ROOT);
            String path = url.getRawPath();
            if (path == null || !path.matches("/[A-Za-z0-9/_:.~+=-]{12,1500}")
                    || !path.equals(url.normalize().getRawPath())) return false;
            return ("fcm.googleapis.com".equals(host) && path.startsWith("/fcm/send/"))
                    || ("updates.push.services.mozilla.com".equals(host) && path.startsWith("/wpush/"))
                    || host.endsWith(".push.apple.com")
                    || host.endsWith(".notify.windows.com")
                    || host.endsWith(".wns.windows.com");
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    static boolean hasSubscriptionKeys(String publicKey, String auth) {
        try {
            byte[] point = Base64.getUrlDecoder().decode(publicKey);
            return point.length == 65 && point[0] == 4 && Base64.getUrlDecoder().decode(auth).length == 16;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    int send(String endpoint, String key, String auth, byte[] payload, int ttl)
            throws IOException, GeneralSecurityException, JoseException, InterruptedException {
        return http.send(prepare(endpoint, key, auth, payload, ttl), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    HttpRequest prepare(String endpoint, String key, String auth, byte[] payload, int ttl)
            throws IOException, GeneralSecurityException, JoseException {
        var notification = new Notification(endpoint, key, auth, payload, ttl);
        var post = pushService.preparePost(notification, Encoding.AES128GCM);
        var request = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(6))
                .POST(HttpRequest.BodyPublishers.ofByteArray(EntityUtils.toByteArray(post.getEntity())));
        for (var header : post.getAllHeaders()) {
            request.header(header.getName(), header.getValue());
        }
        return request.build();
    }
}
