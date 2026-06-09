package com.huawei.game.server;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.huawei.game.Game.GameException;
import com.huawei.game.Game.GameRoundManager;
import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.model.GameActions;
import com.huawei.game.model.GameReady;
import com.huawei.game.model.GameRegistration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DirectorLifecycleTest {
    @AfterEach
    void clearOverrides() {
        System.clearProperty("game.player.number");
        System.clearProperty("game.output.replayFilePath");
        System.clearProperty("game.output.debugReplayFilePath");
        System.clearProperty("game.output.dataFilePath");
        System.clearProperty("game.runtimeSettings.roundMaxTimeout");
        Director.INSTANCE.getGameContext().clear();
    }

    @Test
    void resetRejectsSinglePlayerConfiguration() {
        System.setProperty("game.player.number", "1");

        assertThatThrownBy(Director.INSTANCE::reset)
                .isInstanceOf(GameException.class)
                .hasMessageContaining("exactly 2");
    }

    @Test
    void registrationStartReadyAndFirstInquireLifecycle(@TempDir Path tempDir) {
        System.setProperty("game.output.replayFilePath", tempDir.resolve("reply.txt").toString());
        System.setProperty("game.output.debugReplayFilePath", tempDir.resolve("debug_reply.txt").toString());
        System.setProperty("game.output.dataFilePath", tempDir.resolve("result.json").toString());

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redStart = new ArrayList<>();
        List<String> blueStart = new ArrayList<>();
        director.registerPlayer(registration(1001, "red"), redStart::add);
        assertThat(redStart).isEmpty();

        director.registerPlayer(registration(2002, "blue"), blueStart::add);
        assertThat(redStart).hasSize(1);
        assertThat(blueStart).hasSize(1);
        JSONObject start = frame(redStart.get(0));
        assertThat(start.getString("msg_name")).isEqualTo("start");
        assertThat(start.getJSONObject("msg_data").getJSONArray("players")).hasSize(2);
        assertThat(start.getJSONObject("msg_data").getJSONObject("map").getIntValue("maxX")).isEqualTo(80);

        List<String> redInquire = new ArrayList<>();
        List<String> blueInquire = new ArrayList<>();
        director.playerReady(ready(1001), redInquire::add);
        assertThat(redInquire).isEmpty();

        director.playerReady(ready(2002), blueInquire::add);
        assertThat(redInquire).hasSize(1);
        assertThat(blueInquire).hasSize(1);
        JSONObject inquire = frame(redInquire.get(0));
        assertThat(inquire.getString("msg_name")).isEqualTo("inquire");
        assertThat(inquire.getJSONObject("msg_data").getIntValue("round")).isEqualTo(1);
        assertThat(inquire.getJSONObject("msg_data").getJSONArray("players")).hasSize(2);
    }

    @Test
    void waitsForRoundWindowBeforeAdvancingEvenWhenAllActionsArrive(@TempDir Path tempDir) {
        System.setProperty("game.output.replayFilePath", tempDir.resolve("reply.txt").toString());
        System.setProperty("game.output.debugReplayFilePath", tempDir.resolve("debug_reply.txt").toString());
        System.setProperty("game.output.dataFilePath", tempDir.resolve("result.json").toString());
        System.setProperty("game.runtimeSettings.roundMaxTimeout", "1000");

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redMessages = new ArrayList<>();
        List<String> blueMessages = new ArrayList<>();
        director.registerPlayer(registration(1001, "red"), redMessages::add);
        director.registerPlayer(registration(2002, "blue"), blueMessages::add);
        director.playerReady(ready(1001), redMessages::add);
        director.playerReady(ready(2002), blueMessages::add);

        assertThat(redMessages).extracting(message -> frame(message).getString("msg_name"))
                .containsExactly("start", "inquire");
        assertThat(blueMessages).extracting(message -> frame(message).getString("msg_name"))
                .containsExactly("start", "inquire");

        director.playerAction(waitAction(1001, 1), redMessages::add);
        director.playerAction(waitAction(2002, 1), blueMessages::add);

        assertThat(director.getGameContext().getRequiredBean(GameRoundManager.class).getRound()).isEqualTo(1);
        assertThat(redMessages).extracting(message -> frame(message).getString("msg_name"))
                .containsExactly("start", "inquire");
        assertThat(blueMessages).extracting(message -> frame(message).getString("msg_name"))
                .containsExactly("start", "inquire");
    }

    private GameRegistration registration(int playerId, String name) {
        GameRegistration registration = new GameRegistration();
        registration.setPlayerId(playerId);
        registration.setPlayerName(name);
        registration.setVersion("test");
        return registration;
    }

    private GameReady ready(int playerId) {
        GameReady ready = new GameReady();
        ready.setPlayerId(playerId);
        return ready;
    }

    private GameActions waitAction(int playerId, int round) {
        GameActions actions = new GameActions();
        actions.setPlayerId(playerId);
        actions.setRound(round);
        actions.getActions().add(RoleAction.builder().action(ActionType.WAIT).build());
        return actions;
    }

    private JSONObject frame(String message) {
        return JSON.parseObject(message.substring(5));
    }
}
