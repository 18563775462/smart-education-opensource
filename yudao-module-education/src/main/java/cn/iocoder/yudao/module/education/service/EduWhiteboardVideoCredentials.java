package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardVideoVO.DesktopChallenge;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardVideoVO.PlaybackTicket;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.WHITEBOARD_VIDEO_DESKTOP_REQUIRED;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.WHITEBOARD_VIDEO_UNAVAILABLE;

@Component
@Slf4j
class EduWhiteboardVideoCredentials {

    private static final Duration CHALLENGE_TTL = Duration.ofMinutes(1);
    private static final Duration TICKET_TTL = Duration.ofHours(2);
    private static final Pattern TOKEN_PATTERN = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final Pattern SIGNATURE_PATTERN = Pattern.compile("[A-Za-z0-9_-]{86}");
    private static final String CHALLENGE_PREFIX = "education:whiteboard-video:challenge:";
    private static final String TICKET_PREFIX = "education:whiteboard-video:ticket:";
    private static final DefaultRedisScript<Long> CONSUME_CHALLENGE = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final Map<String, PublicKey> desktopKeys;
    private final SecureRandom random = new SecureRandom();

    EduWhiteboardVideoCredentials(StringRedisTemplate redis,
            @Value("${edu.whiteboard.video.desktop-public-keys:}") String configuredKeys) {
        this.redis = redis;
        this.desktopKeys = parsePublicKeys(configuredKeys);
    }

    DesktopChallenge challenge(String purpose, long resourceId) {
        requireConfiguredKeys();
        String nonce = newToken();
        redis.opsForValue().set(CHALLENGE_PREFIX + nonce, challengeOwner(purpose, resourceId), CHALLENGE_TTL);
        return new DesktopChallenge(nonce, Instant.now().plus(CHALLENGE_TTL).toString());
    }

    String validateSignature(String nonce, String signature, String purpose, long resourceId) {
        requireConfiguredKeys();
        if (!validToken(nonce) || !validSignature(signature)) {
            throw exception(WHITEBOARD_VIDEO_DESKTOP_REQUIRED);
        }
        byte[] payload = ("whiteboard-video:v1\n" + nonce + "\n" + purpose + "\n" + resourceId)
                .getBytes(StandardCharsets.UTF_8);
        byte[] proof = Base64.getUrlDecoder().decode(signature);
        for (Map.Entry<String, PublicKey> key : desktopKeys.entrySet()) {
            if (matches(key.getValue(), payload, proof)) {
                return key.getKey();
            }
        }
        throw exception(WHITEBOARD_VIDEO_DESKTOP_REQUIRED);
    }

    void consumeChallenge(String nonce, String purpose, long resourceId) {
        Long consumed = redis.execute(CONSUME_CHALLENGE, List.of(CHALLENGE_PREFIX + nonce),
                challengeOwner(purpose, resourceId));
        if (!Long.valueOf(1).equals(consumed)) {
            throw exception(WHITEBOARD_VIDEO_DESKTOP_REQUIRED);
        }
    }

    PlaybackTicket issueTicket(long recordingId, int quality, String keyFingerprint) {
        String ticket = newToken();
        String scope = TenantContextHolder.getRequiredTenantId() + ":" + recordingId + ":" + quality
                + ":" + keyFingerprint;
        redis.opsForValue().set(TICKET_PREFIX + ticket, scope, TICKET_TTL);
        return new PlaybackTicket(ticket, Instant.now().plus(TICKET_TTL).toString());
    }

    Long findTicketTenant(String ticket, long recordingId, int quality, String mediaProof) {
        if (!validToken(ticket) || quality > 360 && !validSignature(mediaProof)) {
            return null;
        }
        String scope = redis.opsForValue().get(TICKET_PREFIX + ticket);
        if (scope == null) {
            return null;
        }
        String[] parts = scope.split(":", -1);
        if (parts.length != 4 || !parts[1].equals(Long.toString(recordingId))
                || !parts[2].equals(Integer.toString(quality))) {
            return null;
        }
        if (quality > 360) {
            PublicKey key = desktopKeys.get(parts[3]);
            byte[] payload = ("whiteboard-video:media:v1\n" + ticket).getBytes(StandardCharsets.UTF_8);
            if (key == null || !matches(key, payload, Base64.getUrlDecoder().decode(mediaProof))) {
                return null;
            }
        }
        return Long.parseLong(parts[0]);
    }

    private void requireConfiguredKeys() {
        if (desktopKeys.isEmpty()) {
            throw exception(WHITEBOARD_VIDEO_UNAVAILABLE, "请联系管理员配置桌面客户端公钥");
        }
    }

    private String challengeOwner(String purpose, long resourceId) {
        return TenantContextHolder.getRequiredTenantId() + ":" + SecurityFrameworkUtils.getLoginUserId()
                + ":" + purpose + ":" + resourceId;
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static boolean validToken(String token) {
        return token != null && TOKEN_PATTERN.matcher(token).matches();
    }

    private static boolean validSignature(String signature) {
        return signature != null && SIGNATURE_PATTERN.matcher(signature).matches();
    }

    private static boolean matches(PublicKey key, byte[] payload, byte[] proof) {
        try {
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(key);
            verifier.update(payload);
            return verifier.verify(proof);
        } catch (GeneralSecurityException ex) {
            return false;
        }
    }

    private static Map<String, PublicKey> parsePublicKeys(String configuredKeys) {
        if (configuredKeys.isBlank()) {
            return Map.of();
        }
        Map<String, PublicKey> keys = new LinkedHashMap<>();
        try {
            KeyFactory factory = KeyFactory.getInstance("Ed25519");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String key : configuredKeys.split(",")) {
                PublicKey publicKey = factory.generatePublic(
                        new X509EncodedKeySpec(Base64.getDecoder().decode(key.trim())));
                String fingerprint = Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest(publicKey.getEncoded()));
                keys.put(fingerprint, publicKey);
            }
            return Map.copyOf(keys);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            log.error("Invalid Ed25519 public key in edu.whiteboard.video.desktop-public-keys; desktop video is disabled");
            return Map.of();
        }
    }
}
