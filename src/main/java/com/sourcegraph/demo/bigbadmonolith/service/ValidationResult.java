package com.sourcegraph.demo.bigbadmonolith.service;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public record ValidationResult(List<String> errors, List<String> warnings) {
    public ValidationResult {
        errors = List.copyOf(errors);
        warnings = List.copyOf(warnings);
    }

    public boolean isValid() {
        return errors.isEmpty();
    }

    String asText() {
        return Stream.concat(errors.stream(), warnings.stream()).collect(Collectors.joining(" "));
    }
}
