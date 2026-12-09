package com.boloenglish.tutor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.boloenglish.ai.ProviderKeys;
import com.boloenglish.auth.User;
import com.boloenglish.auth.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/sessions")
public class SessionController {
    private final TutorService tutor;
    private final UserService users;

    public SessionController(TutorService tutor, UserService users) {
        this.tutor = tutor;
        this.users = users;
    }

    /** Starts a practice session, an exam or a level check and returns the tutor's opening line. */
    @PostMapping
    public ObjectNode start(@AuthenticationPrincipal Jwt jwt, @RequestBody JsonNode body, HttpServletRequest request) {
        return tutor.start(users.current(jwt), body, ProviderKeys.from(request));
    }

    @GetMapping
    public ArrayNode history(@AuthenticationPrincipal Jwt jwt) {
        return tutor.history(users.current(jwt));
    }

    @GetMapping("/{id}")
    public ObjectNode detail(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return tutor.detail(tutor.require(users.current(jwt), id));
    }

    /** What the learner said (already transcribed) plus the app's measurements of the recording. */
    @PostMapping("/{id}/turn")
    public ObjectNode turn(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id, @RequestBody JsonNode body, HttpServletRequest request) {
        User user = users.current(jwt);
        return tutor.turn(user, tutor.require(user, id), body, ProviderKeys.from(request));
    }

    /** A group discussion carries on without the learner: they stayed silent after a beat, or passed. */
    @PostMapping("/{id}/advance")
    public ObjectNode advance(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id, @RequestBody(required = false) JsonNode body,
                              HttpServletRequest request) {
        User user = users.current(jwt);
        return tutor.advance(user, tutor.require(user, id), body, ProviderKeys.from(request));
    }

    /** A change of level, topic, scenario or tutor in the middle of a conversation. */
    @PostMapping("/{id}/steer")
    public ObjectNode steer(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id, @RequestBody JsonNode body, HttpServletRequest request) {
        User user = users.current(jwt);
        return tutor.steer(user, tutor.require(user, id), body, ProviderKeys.from(request));
    }

    @PostMapping("/{id}/finish")
    public ObjectNode finish(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id, HttpServletRequest request) {
        User user = users.current(jwt);
        return tutor.finish(user, tutor.require(user, id), ProviderKeys.from(request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        tutor.delete(tutor.require(users.current(jwt), id));
        return ResponseEntity.noContent().build();
    }
}
