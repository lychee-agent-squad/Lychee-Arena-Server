package com.huawei.game.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LycheeRuleSetDefaultValuesTest {
    @Test
    void defaultsMatchDesignDocumentAndRuleSetConfig() {
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        RuntimeSettings runtimeSettings = new RuntimeSettings();

        assertThat(runtimeSettings.getMaxGameRound()).isEqualTo(600);
        assertThat(runtimeSettings.getMaxTime()).isEqualTo(600);
        assertThat(runtimeSettings.getRoundMaxTimeout()).isEqualTo(1000);
        assertThat(runtimeSettings.getMaxRegisterTimeout()).isEqualTo(30000);
        assertThat(runtimeSettings.getMaxReadyTimeout()).isEqualTo(30000);

        assertThat(ruleSet.getScoring().getDeliveryScore()).isEqualTo(240);
        assertThat(ruleSet.getScoring().getDeliveryScoreFullTaskScore()).isEqualTo(180);
        assertThat(ruleSet.getScoring().getDeliveryScoreMinFactor()).isEqualTo(0.5D);
        assertThat(ruleSet.getScoring().getGoodFruitScore()).isEqualTo(180);
        assertThat(ruleSet.getScoring().getFreshnessScore()).isEqualTo(180);
        assertThat(ruleSet.getScoring().getTimeScore()).isEqualTo(70);
        assertThat(ruleSet.getScoring().getTaskScoreCap()).isEqualTo(180);
        assertThat(ruleSet.getScoring().getBountyScoreCap()).isEqualTo(80);
        assertThat(ruleSet.getScoring().getUnfinishedTaskScoreCap()).isEqualTo(80);
        assertThat(ruleSet.getScoring().getUnfinishedBountyScoreCap()).isEqualTo(25);
        assertThat(ruleSet.getScoring().getTimeScoreFullTaskScore()).isEqualTo(90);
        assertThat(ruleSet.getScoring().getTaskMilestoneBonuses())
                .containsEntry("60", 15)
                .containsEntry("90", 20)
                .containsEntry("110", 15);
        assertThat(ruleSet.getScoring().getBountyCompletionBonus()).isEqualTo(20);
        assertThat(ruleSet.getWindow().getDrawRepeatSuppressRound()).isEqualTo(18);
        assertThat(ruleSet.getSquad().getMountainFogScoutExtraRound()).isEqualTo(2);
        assertThat(ruleSet.getSquad().getScoutMarkerProcessReduceRound()).isEqualTo(3);
        assertThat(ruleSet.getTasks().getMaxInstances()).isEqualTo(15);
        assertThat(ruleSet.getTasks().getMaxActive()).isEqualTo(9);
        assertThat(ruleSet.getObstacles().getMainClearRound()).isEqualTo(6);

        LycheeRuleSet.ResourceStock resourceStock = new LycheeRuleSet.ResourceStock();
        assertThat(resourceStock.getClaimRound()).isEqualTo(2);
    }
}
