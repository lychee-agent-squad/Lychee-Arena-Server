package com.huawei.game.config;

import lombok.Getter;
import lombok.Setter;

/**
 * 荔枝争运战规则配置入口。具体规则设定统一放在 ruleSetPath 指向的 JSON 中。
 */
@Getter
@Setter
public class LycheeRuleConfig {
    /** 规则集文件路径。 */
    private String ruleSetPath = "classpath:lychee-rule-set.json";
}
