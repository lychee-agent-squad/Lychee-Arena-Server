package com.huawei.game.action;
import com.huawei.game.model.Position;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.util.List;

/**
 * @FileName RoleAction
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
@NoArgsConstructor
@Builder(builderClassName = "Builder")
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class RoleAction {
    private int id = -1;

    @lombok.Builder.Default
    private int roleId = -1;

    private ActionType action;

    @lombok.Builder.Default
    private int skillId = -1;

    private Position position;

    /**
     * 路线图模式下的目标站点，例如 S07。
     */
    private String targetNodeId;

    /**
     * PICK选择主车队，必选
     */
    private List<Integer> roles;

    /**
     * MAKE生产小分队，必选
     */
    @lombok.Builder.Default
    private int num = -1;

    // 是否已经执行过
    @lombok.Builder.Default
    private boolean executed = false;
}
