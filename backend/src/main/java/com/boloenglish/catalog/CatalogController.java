package com.boloenglish.catalog;

import com.boloenglish.pronunciation.PronunciationAssessor;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CatalogController {
    private final JsonNode served;

    public CatalogController(Catalog catalog, PronunciationAssessor pronunciation) {
        // the fixed data plus what this server can do, so the apps offer only what will work
        ObjectNode copy = catalog.root().deepCopy();
        copy.putObject("features").put("pronunciation", pronunciation.available());
        this.served = copy;
    }

    /** Public: the apps need it to draw the sign-in screen and the pickers. */
    @GetMapping("/api/catalog")
    public JsonNode catalog() {
        return served;
    }
}
