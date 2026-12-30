package com.boloenglish.pronunciation;

import com.boloenglish.auth.UserService;
import com.boloenglish.common.ApiException;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/speech")
public class PronunciationController {
    private static final int MAX_TEXT = 300;

    private final PronunciationAssessor assessor;
    private final PronunciationFeedback feedback;
    private final UserService users;

    public PronunciationController(PronunciationAssessor assessor, PronunciationFeedback feedback, UserService users) {
        this.assessor = assessor;
        this.feedback = feedback;
        this.users = users;
    }

    /**
     * The "say it" check, sound by sound: the learner says a word or a sentence they were shown, and every word
     * comes back with a score and the sounds that went wrong. Needs no key from the learner.
     */
    @PostMapping(path = "/pronunciation", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ObjectNode check(@AuthenticationPrincipal Jwt jwt, @RequestPart("file") MultipartFile file,
                            @RequestParam String target) throws IOException {
        users.current(jwt);
        String wanted = target.replaceAll("\\s+", " ").trim();
        if (wanted.isEmpty() || wanted.length() > MAX_TEXT) throw ApiException.badRequest("Nothing to check.");
        byte[] wav = file.getBytes();
        if (wav.length < 1000) throw ApiException.badRequest("That recording was too short.");
        return feedback.describe(assessor.assess(wav, wanted));
    }
}
