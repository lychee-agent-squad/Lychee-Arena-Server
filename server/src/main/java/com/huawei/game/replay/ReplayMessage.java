package com.huawei.game.replay;
import com.alibaba.fastjson.annotation.JSONField;

import com.huawei.game.Game.GameContexts;
import com.huawei.game.config.GameConfig;
import com.huawei.game.config.MessageConfig;
import com.huawei.game.config.MessageType;
import lombok.EqualsAndHashCode;
import lombok.Getter;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
/**
 * @FileName ReplayMessage
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@EqualsAndHashCode
public class ReplayMessage {
    static class MessageParameter {
        private final String key;

        private final String value;

        public MessageParameter(String key, String value) {
            this.key = key;
            this.value = value;
        }

        public String replace(String input) {
            return input.replace("${" + key + "}", value);
        }
    }

    @JSONField(serialize = false)
    private static final AtomicBoolean FIRST_BLOOD_REPLAYED = new AtomicBoolean(false);

    @JSONField(serialize = false)
    private static List<MessageConfig> messageConfigs = new ArrayList<>();

    private final MessageType type;

    private final String message;

    private ReplayMessage(MessageType type, String message) {
        this.type = type;
        this.message = message;
    }

    static void reset() {
        FIRST_BLOOD_REPLAYED.set(false);
        messageConfigs = GameContexts.getGameContext().getRequiredBean(GameConfig.class).getMessages();
    }

    public static boolean isFirstBloodReplayed() {
        return FIRST_BLOOD_REPLAYED.get();
    }

    public static Set<ReplayMessage> getRoundMessages(int round) {
        return messageConfigs.stream()
                .filter(mc -> mc.getRound() == round)
                .map(mc -> new ReplayMessage(MessageType.ROUND, mc.getTemplate()))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    public static Optional<ReplayMessage> heroGeneralKilledByUnit(String playerName, String heroName,
                                                                  String killerPlayerName, String unitName) {
        return messageWithParameters(MessageType.GENERAL_HERO_KILLED, new MessageParameter("player_name", playerName),
                new MessageParameter("hero_name", heroName), new MessageParameter("killer_player_name", killerPlayerName),
                new MessageParameter("unit_name", unitName));
    }

    public static Optional<ReplayMessage> heroGeneralKilledByNeutral(String playerName, String heroName,
                                                                     String unitName) {
        return messageWithParameters(MessageType.GENERAL_HERO_KILLED_BY_NEUTRAL,
                new MessageParameter("player_name", playerName), new MessageParameter("hero_name", heroName),
                new MessageParameter("unit_name", unitName));
    }

    public static Optional<ReplayMessage> heroTitledKilledByHero(String playerName, String heroName,
                                                                 String killerPlayerName, String killerHeroName, String heroTitle) {
        return messageWithParameters(MessageType.GENERAL_TITLED_HERO_KILLED,
                new MessageParameter("player_name", playerName), new MessageParameter("hero_name", heroName),
                new MessageParameter("killer_player_name", killerPlayerName),
                new MessageParameter("killer_hero_name", killerHeroName), new MessageParameter("hero_title", heroTitle));
    }

    public static Optional<ReplayMessage> cityKilledByPlayer(MessageType messageType, String playerName) {
        return messageWithParameters(messageType,
                new MessageParameter("player_name", playerName));
    }

    public static Optional<ReplayMessage> strongholdWillStart(MessageType messageType, int round) {
        return messageWithParameters(messageType,
                new MessageParameter("round", String.valueOf(round)));
    }

    public static Optional<ReplayMessage> singleMessage(MessageType messageType, String playerName, String heroName) {
        if (messageType == MessageType.HERO_GOT_FIRST_BLOOD) {
            if (FIRST_BLOOD_REPLAYED.get()) {
                return Optional.empty();
            }
            FIRST_BLOOD_REPLAYED.set(true);
        }
        return messageWithParameters(messageType, new MessageParameter("player_name", playerName),
                new MessageParameter("hero_name", heroName));
    }

    private static Optional<ReplayMessage> messageWithParameters(MessageType messageType,
                                                                 MessageParameter... parameters) {
        return messageConfigs.stream()
                .filter(mc -> mc.getType() == messageType)
                .map(mc -> new ReplayMessage(messageType, resolve(mc.getTemplate(), parameters)))
                .findFirst();
    }

    private static String resolve(String template, MessageParameter... parameters) {
        String message = template;
        for (MessageParameter parameter : parameters) {
            message = parameter.replace(message);
        }
        return message;
    }
}
