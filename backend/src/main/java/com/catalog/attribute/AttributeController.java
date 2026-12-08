package com.catalog.attribute;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/attributes")
public class AttributeController {

    private final AttributeRepository attributes;

    public AttributeController(AttributeRepository attributes) {
        this.attributes = attributes;
    }

    /** All attribute definitions (bounded: a few hundred), optionally restricted to one type. */
    @GetMapping
    public List<AttributeResponse> list(@RequestParam(required = false) AttributeType type) {
        return attributes.findAll(type);
    }
}
