package com.boloenglish.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CatalogController {
    private final Catalog catalog;

    public CatalogController(Catalog catalog) {
        this.catalog = catalog;
    }

    /** Public: the apps need it to draw the sign-in screen and the pickers. */
    @GetMapping("/api/catalog")
    public JsonNode catalog() {
        return catalog.root();
    }
}
