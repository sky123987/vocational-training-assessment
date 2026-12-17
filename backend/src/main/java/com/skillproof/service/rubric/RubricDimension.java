package com.skillproof.service.rubric;

import java.util.List;

public record RubricDimension(String code, String name, int weight, String color, List<RubricItem> items) {
}