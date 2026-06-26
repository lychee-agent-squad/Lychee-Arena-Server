package com.huawei.game.message;

import com.alibaba.fastjson.JSON;
import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.Game.LycheeTaskState;
import com.huawei.game.config.LycheeRuleSet;
import com.huawei.game.message.inquire.GameInquire;
import com.huawei.game.replay.ReplayPlayer;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class ProtocolCleanupTest {
    @Test
    void replayPlayerDoesNotExposeLegacyObjectOrDashboardFields() {
        assertThat(fieldNames(ReplayPlayer.class))
                .doesNotContain("objs", "dashboard");

        String json = JSON.toJSONString(new ReplayPlayer());

        assertThat(json)
                .doesNotContain("\"objs\"")
                .doesNotContain("\"dashboard\"");
    }

    @Test
    void roleActionDoesNotExposeLegacyCoordinateField() {
        assertThat(fieldNames(RoleAction.class))
                .doesNotContain("position", "id", "roleId", "skillId", "roles", "num", "executed");
    }

    @Test
    void gameInquireDoesNotExposeLegacyPostStationProjection() {
        assertThat(fieldNames(GameInquire.class))
                .doesNotContain("postStationInquires");

        assertThat(JSON.toJSONString(new GameInquire()))
                .doesNotContain("\"postStationInquires\"");
    }

    @Test
    void actionTypeDoesNotExposeRetiredPreparationAndLegacyAliasActions() {
        assertThat(Arrays.stream(ActionType.values())
                .map(Enum::name)
                .collect(Collectors.toList()))
                .doesNotContain("PICK", "MAKE", "BUFF", "AC", "SG", "route", "checkpoint");
    }

    @Test
    void roleActionAcceptsUppercaseDockAliasForClientCompatibility() {
        RoleAction action = JSON.parseObject("{\"action\":\"DOCK\",\"targetNodeId\":\"S04\"}", RoleAction.class);
        RoleAction legacyAction = JSON.parseObject("{\"action\":\"dock\",\"targetNodeId\":\"S04\"}", RoleAction.class);

        assertThat(action.getAction().name()).isEqualTo("DOCK");
        assertThat(legacyAction.getAction().name()).isEqualTo("dock");
        assertThat(action.getTargetNodeId()).isEqualTo("S04");
    }

    @Test
    void taskModelDoesNotExposeLegacyRushTaskCompatibility() throws Exception {
        assertThat(fieldNames(LycheeRuleSet.TaskRefreshRule.class))
                .doesNotContain("rush");
        assertThat(fieldNames(LycheeTaskState.class))
                .doesNotContain("rush");

        String taskServiceSource = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/huawei/game/Game/LycheeTaskService.java")), StandardCharsets.UTF_8);

        assertThat(taskServiceSource)
                .doesNotContain("RUSH_VERIFY_GATE")
                .doesNotContain("T09")
                .doesNotContain("isRush()")
                .doesNotContain("setRush(");
    }

    private static java.util.List<String> fieldNames(Class<?> type) {
        return Arrays.stream(type.getDeclaredFields())
                .map(Field::getName)
                .collect(Collectors.toList());
    }
}
