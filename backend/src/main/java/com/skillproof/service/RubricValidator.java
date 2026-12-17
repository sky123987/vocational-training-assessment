package com.skillproof.service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.skillproof.service.rubric.Rubric;
import com.skillproof.service.rubric.RubricDimension;
import com.skillproof.service.rubric.RubricItem;

/**
 * Rubric 合法性校验：维度权重合计 100，每维度观测点分值合计等于权重，
 * 维度 code 唯一，观测点 code 在整份 rubric 内全局唯一，且无空值。
 */
public final class RubricValidator {

    private RubricValidator() {
    }

    public static void validate(Rubric rubric) {
        if (rubric == null) {
            throw new IllegalArgumentException("rubric 不能为空");
        }
        if (rubric.title() == null || rubric.title().isBlank()) {
            throw new IllegalArgumentException("rubric 标题不能为空");
        }
        List<RubricDimension> dimensions = rubric.dimensions();
        if (dimensions == null || dimensions.isEmpty()) {
            throw new IllegalArgumentException("至少需要一个评分维度");
        }
        Set<String> dimCodes = new HashSet<>();
        Set<String> globalItemCodes = new HashSet<>();
        double weightSum = 0;
        for (RubricDimension dim : dimensions) {
            if (dim.code() == null || dim.code().isBlank()) {
                throw new IllegalArgumentException("维度 code 不能为空");
            }
            if (!dimCodes.add(dim.code())) {
                throw new IllegalArgumentException("维度 code 重复：" + dim.code());
            }
            if (dim.name() == null || dim.name().isBlank()) {
                throw new IllegalArgumentException("维度名称不能为空：" + dim.code());
            }
            if (dim.weight() <= 0) {
                throw new IllegalArgumentException("维度权重必须大于 0：" + dim.name());
            }
            weightSum += dim.weight();
            List<RubricItem> items = dim.items();
            if (items == null || items.isEmpty()) {
                throw new IllegalArgumentException("维度至少需要一个观测点：" + dim.name());
            }
            double itemMaxSum = 0;
            for (RubricItem item : items) {
                if (item.code() == null || item.code().isBlank()) {
                    throw new IllegalArgumentException("观测点 code 不能为空：" + dim.name());
                }
                if (!globalItemCodes.add(item.code())) {
                    throw new IllegalArgumentException("观测点 code 在 rubric 内必须全局唯一，重复：" + item.code());
                }
                if (item.name() == null || item.name().isBlank()) {
                    throw new IllegalArgumentException("观测点名称不能为空：" + item.code());
                }
                if (item.max() <= 0) {
                    throw new IllegalArgumentException("观测点分值必须大于 0：" + item.name());
                }
                itemMaxSum += item.max();
            }
            if (Math.abs(itemMaxSum - dim.weight()) > 0.01) {
                throw new IllegalArgumentException(
                        String.format("维度「%s」观测点分值合计 %.1f 与权重 %d 不一致", dim.name(), itemMaxSum, dim.weight()));
            }
        }
        if (Math.abs(weightSum - 100.0) > 0.01) {
            throw new IllegalArgumentException("维度权重合计必须为 100，当前为 " + Math.round(weightSum * 10.0) / 10.0);
        }
    }
}