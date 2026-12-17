package com.skillproof.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.skillproof.service.rubric.Rubric;
import com.skillproof.service.rubric.RubricDimension;
import com.skillproof.service.rubric.RubricItem;

class RubricValidatorGlobalCodeTest {

    @Test
    void duplicateItemCodeAcrossDimensionsRejected() {
        RubricItem i1 = new RubricItem("dup", "A", 50, "Manual");
        RubricItem i2 = new RubricItem("dup", "B", 50, "Manual");
        RubricDimension d1 = new RubricDimension("d1", "D1", 50, "#6366f1", List.of(i1));
        RubricDimension d2 = new RubricDimension("d2", "D2", 50, "#8b5cf6", List.of(i2));
        Rubric rubric = new Rubric("T", List.of(d1, d2));
        assertThrows(IllegalArgumentException.class, () -> RubricValidator.validate(rubric));
    }

    @Test
    void uniqueItemCodesAccepted() {
        RubricItem i1 = new RubricItem("a", "A", 50, "Manual");
        RubricItem i2 = new RubricItem("b", "B", 50, "Manual");
        RubricDimension d1 = new RubricDimension("d1", "D1", 50, "#6366f1", List.of(i1));
        RubricDimension d2 = new RubricDimension("d2", "D2", 50, "#8b5cf6", List.of(i2));
        Rubric rubric = new Rubric("T", List.of(d1, d2));
        assertDoesNotThrow(() -> RubricValidator.validate(rubric));
    }
}