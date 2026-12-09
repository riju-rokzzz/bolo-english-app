package com.boloenglish.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.boloenglish.common.ApiException;
import com.boloenglish.common.Json;
import com.boloenglish.tutor.LevelService;
import com.boloenglish.tutor.WeakTracker;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController {
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final UserRepository users;
    private final UserService userService;
    private final PasswordEncoder passwords;
    private final WeakTracker weakTracker;
    private final LevelService levels;
    private final Json json;

    public AuthController(UserRepository users, UserService userService, PasswordEncoder passwords,
                          WeakTracker weakTracker, LevelService levels, Json json) {
        this.users = users;
        this.userService = userService;
        this.passwords = passwords;
        this.weakTracker = weakTracker;
        this.levels = levels;
        this.json = json;
    }

    @PostMapping("/api/auth/register")
    public ObjectNode register(@RequestBody JsonNode body) {
        String email = Json.text(body, "email", "").toLowerCase(Locale.ROOT);
        String password = body.path("password").asText("");
        String name = Json.text(body, "name", "");
        if (!EMAIL.matcher(email).matches() || email.length() > 254) throw ApiException.badRequest("Enter a valid email address.");
        if (password.length() < 8 || password.length() > 72) throw ApiException.badRequest("Use a password of 8 to 72 characters.");
        if (name.isEmpty() || name.length() > 80) throw ApiException.badRequest("Enter your name (up to 80 characters).");
        if (users.existsByEmail(email)) throw new ApiException(HttpStatus.CONFLICT, "An account with that email already exists. Sign in instead.");
        User user = new User();
        user.setEmail(email);
        user.setName(name);
        user.setPasswordHash(passwords.encode(password));
        users.save(user);
        return session(user);
    }

    @PostMapping("/api/auth/login")
    public ObjectNode login(@RequestBody JsonNode body) {
        String email = Json.text(body, "email", "").toLowerCase(Locale.ROOT);
        String password = body.path("password").asText("");
        User user = users.findByEmail(email).orElse(null);
        // the same answer for an unknown email and a wrong password
        if (user == null || !passwords.matches(password, user.getPasswordHash()))
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Email or password is incorrect.");
        return session(user);
    }

    @GetMapping("/api/me")
    public ObjectNode me(@AuthenticationPrincipal Jwt jwt) {
        User user = userService.current(jwt);
        ObjectNode o = json.object();
        o.set("user", userService.view(user));
        o.set("settings", userService.settings(user));
        o.set("focus", weakTracker.focusView(weakTracker.load(user)));
        o.set("level", levels.status(user));
        return o;
    }

    @PutMapping("/api/me/settings")
    public ObjectNode updateSettings(@AuthenticationPrincipal Jwt jwt, @RequestBody JsonNode body) {
        return userService.updateSettings(userService.current(jwt), body);
    }

    /** The learner picks a level, accepts a level check result, or undoes a promotion. */
    @PutMapping("/api/me/level")
    public ObjectNode setLevel(@AuthenticationPrincipal Jwt jwt, @RequestBody JsonNode body) {
        return levels.set(userService.current(jwt), body);
    }

    /** "Forget my weak points". */
    @DeleteMapping("/api/me/weak")
    public ObjectNode forgetWeak(@AuthenticationPrincipal Jwt jwt) {
        User user = userService.current(jwt);
        user.setWeakJson(null);
        users.save(user);
        return weakTracker.focusView(weakTracker.load(user));
    }

    private ObjectNode session(User user) {
        ObjectNode o = json.object();
        o.put("token", userService.issueToken(user));
        o.set("user", userService.view(user));
        o.set("settings", userService.settings(user));
        o.set("focus", weakTracker.focusView(weakTracker.load(user)));
        o.set("level", levels.status(user));
        return o;
    }
}
