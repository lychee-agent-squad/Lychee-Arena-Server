package com.huawei.game.Game;

import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.GameConfig;
import com.huawei.game.config.LycheeRuleConfig;
import com.huawei.game.config.RuntimeSettings;
import com.huawei.game.model.GameActions;
import com.huawei.game.utils.JsonUtils;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;

import static org.assertj.core.api.Assertions.assertThat;

class LycheeGameRoleKeeperTest {
    private final LycheeGameRoleKeeper keeper = new LycheeGameRoleKeeper();

    @Test
    void loadMapFromJsonWithNodesAndEdges() {
        GameStartMap map = JsonUtils.readObject("classpath:game-start-map.json", GameStartMap.class);

        assertThat(map).isNotNull();
        assertThat(map.getMaxX()).isEqualTo(8);
        assertThat(map.getNodes()).extracting(GameMapNode::getNodeId).contains("S01", "S05");
        assertThat(map.getEdges()).extracting(GameMapEdge::getEdgeId).contains("E01", "E04");
    }

    @Test
    void moveConsumesOneTickProgressAndFreshnessWithoutRegistration() {
        GameContext context = createContext(defaultConfig(), simpleMap(2));
        keeper.init(context);

        appendMove(context, 1, 1001, "S02");
        appendMove(context, 1, 2002, "S02");
        keeper.beforeAction(context);
        keeper.action(context);

        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        assertThat(red.getCurrentNodeId()).isEqualTo("S01");
        assertThat(red.getNextNodeId()).isEqualTo("S02");
        assertThat(red.getMoveProgress()).isEqualTo(0.5D);
        assertThat(red.getFreshness()).isEqualTo(99.5D);
        assertThat(red.getGoodFruit()).isEqualTo(100);
    }

    @Test
    void freshnessCrossingThresholdTurnsGoodFruitToBadFruit() {
        GameConfig config = defaultConfig();
        config.getLychee().setMovingFreshnessLoss(11.0D);
        GameContext context = createContext(config, simpleMap(2));
        keeper.init(context);

        appendMove(context, 1, 1001, "S02");
        appendMove(context, 1, 2002, "S02");
        keeper.beforeAction(context);
        keeper.action(context);

        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        assertThat(red.getFreshness()).isEqualTo(89.0D);
        assertThat(red.getGoodFruit()).isEqualTo(99);
        assertThat(red.getBadFruit()).isEqualTo(1);
    }

    @Test
    void deliverAtTerminalCalculatesBaseScore() {
        GameContext context = createContext(defaultConfig(), simpleMap(1));
        keeper.init(context);

        appendMove(context, 1, 1001, "S02");
        appendMove(context, 1, 2002, "S02");
        keeper.beforeAction(context);
        keeper.action(context);
        context.getRequiredBean(GameRoundManager.class).nextRound();

        appendDeliver(context, 2, 1001);
        appendDeliver(context, 2, 2002);
        keeper.beforeAction(context);
        keeper.action(context);

        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        assertThat(red.isDelivered()).isTrue();
        assertThat(red.getScoreDetail().getDelivery()).isEqualTo(300);
        assertThat(red.getScoreDetail().getGoodFruit()).isEqualTo(220);
        assertThat(red.getScoreDetail().getFreshness()).isEqualTo(218);
        assertThat(red.getTotalScore()).isEqualTo(877);
    }

    private GameContext createContext(GameConfig config, GameStartMap map) {
        GenericGameContext context = new GenericGameContext();
        context.putBean(config);
        GameBattlefield battlefield = context.getRequiredBean(GameBattlefield.class);
        battlefield.getGameMap().loadMap(map);

        GamePlayerMetadata red = new GamePlayerMetadata(1001);
        red.setPlayerName("red");
        red.setCamp(CampType.RED);
        red.setOnline(true);
        GamePlayerMetadata blue = new GamePlayerMetadata(2002);
        blue.setPlayerName("blue");
        blue.setCamp(CampType.BLUE);
        blue.setOnline(true);
        context.putBean(red.getPlayerId(), red);
        context.putBean(blue.getPlayerId(), blue);
        battlefield.setGamePlayers(new HashMap<Integer, GamePlayerMetadata>() {{
            put(red.getPlayerId(), red);
            put(blue.getPlayerId(), blue);
        }});
        return context;
    }

    private GameConfig defaultConfig() {
        GameConfig config = new GameConfig();
        RuntimeSettings runtimeSettings = new RuntimeSettings();
        runtimeSettings.setMaxTime(600);
        config.setRuntimeSettings(runtimeSettings);
        LycheeRuleConfig lycheeRuleConfig = new LycheeRuleConfig();
        config.setLychee(lycheeRuleConfig);
        return config;
    }

    private GameStartMap simpleMap(int distance) {
        GameStartMap map = new GameStartMap();
        map.setMaxX(3);
        map.setMaxY(1);
        map.setData("5,0,6");

        GameMapNode start = new GameMapNode();
        start.setNodeId("S01");
        start.setName("start");
        start.setX(0);
        start.setY(0);
        start.setStart(true);

        GameMapNode terminal = new GameMapNode();
        terminal.setNodeId("S02");
        terminal.setName("terminal");
        terminal.setX(2);
        terminal.setY(0);
        terminal.setTerminal(true);
        map.setNodes(java.util.Arrays.asList(start, terminal));

        GameMapEdge edge = new GameMapEdge();
        edge.setEdgeId("E01");
        edge.setFromNode("S01");
        edge.setToNode("S02");
        edge.setDistance(distance);
        edge.setBidirectional(true);
        map.setEdges(Collections.singletonList(edge));
        return map;
    }

    private void appendMove(GameContext context, int round, int playerId, String targetNodeId) {
        GameActions actions = new GameActions();
        actions.setRound(round);
        actions.setPlayerId(playerId);
        actions.getActions().add(RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId(targetNodeId)
                .build());
        context.getRequiredBean(GameRoundManager.class).appendActions(actions);
    }

    private void appendDeliver(GameContext context, int round, int playerId) {
        GameActions actions = new GameActions();
        actions.setRound(round);
        actions.setPlayerId(playerId);
        actions.getActions().add(RoleAction.builder().action(ActionType.DELIVER).build());
        context.getRequiredBean(GameRoundManager.class).appendActions(actions);
    }
}
