package com.boloenglish.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.boloenglish.catalog.Catalog;
import com.boloenglish.common.ApiException;
import com.boloenglish.common.Json;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Iterator;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

@Service
public class UserService {
    private final UserRepository users;
    private final JwtEncoder encoder;
    private final Catalog catalog;
    private final Json json;
    private final long ttlHours;

    public UserService(UserRepository users, JwtEncoder encoder, Catalog catalog, Json json,
                       @Value("${app.jwt-ttl-hours}") long ttlHours) {
        this.users = users;
        this.encoder = encoder;
        this.catalog = catalog;
        this.json = json;
        this.ttlHours = ttlHours;
    }

    public String issueToken(User user) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("boloenglish")
                .issuedAt(now)
                .expiresAt(now.plus(ttlHours, ChronoUnit.HOURS))
                .subject(String.valueOf(user.getId()))
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    /** The signed-in user of a request; a token whose user no longer exists is treated as signed out. */
    public User current(Jwt jwt) {
        try {
            return users.findById(Long.parseLong(jwt.getSubject()))
                    .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Please sign in again."));
        } catch (NumberFormatException e) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Please sign in again.");
        }
    }

    /** The user's settings over the catalog defaults, so a setting added later has a value for everyone. */
    public ObjectNode settings(User user) {
        ObjectNode merged = catalog.defaultSettings();
        merged.setAll(json.parseObject(user.getSettingsJson()));
        return merged;
    }

    /**
     * Applies a partial update. Only keys the catalog knows are kept and each keeps the type of its default, so
     * the settings column cannot be used to store arbitrary data (API keys in particular).
     */
    public ObjectNode updateSettings(User user, JsonNode patch) {
        ObjectNode defaults = catalog.defaultSettings();
        ObjectNode stored = json.parseObject(user.getSettingsJson());
        if (patch != null && patch.isObject()) {
            for (Iterator<Map.Entry<String, JsonNode>> it = patch.fields(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> e = it.next();
                JsonNode def = defaults.get(e.getKey());
                JsonNode value = e.getValue();
                if (def == null || value == null) continue;
                if (def.isBoolean() && value.isBoolean()) stored.put(e.getKey(), value.asBoolean());
                else if (def.isTextual() && value.isTextual()) {
                    String text = value.asText().trim();
                    if (text.isEmpty()) stored.remove(e.getKey());
                    else if (text.length() <= 80) stored.put(e.getKey(), text);
                }
            }
        }
        user.setSettingsJson(json.write(stored));
        users.save(user);
        return settings(user);
    }

    public ObjectNode view(User user) {
        ObjectNode o = json.object();
        o.put("id", user.getId());
        o.put("email", user.getEmail());
        o.put("name", user.getName());
        return o;
    }
}
