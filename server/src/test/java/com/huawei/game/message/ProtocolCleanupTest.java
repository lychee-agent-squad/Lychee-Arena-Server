package com.huawei.game.message;

import com.alibaba.fastjson.JSON;
import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.message.inquire.GameInquire;
import com.huawei.game.replay.ReplayPlayer;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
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

    private static java.util.List<String> fieldNames(Class<?> type) {
        return Arrays.stream(type.getDeclaredFields())
                .map(Field::getName)
                .collect(Collectors.toList());
    }
}
