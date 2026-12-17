package com.skillproof.service.rubric;

import java.util.List;

public record Rubric(String title, List<RubricDimension> dimensions) {
}