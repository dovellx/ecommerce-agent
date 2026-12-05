package com.moyz.adi.admin.controller.cs;

import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.cosntant.AdiConstant;
import com.moyz.adi.common.entity.AiModel;
import com.moyz.adi.common.entity.CharacterMemoryInstruction;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.enums.ModelHealthStatus;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.memory.vo.MemoryScope;
import com.moyz.adi.common.service.AiModelService;
import com.moyz.adi.common.service.CharacterMemoryInstructionService;
import com.moyz.adi.common.service.KnowledgeBaseService;
import com.moyz.adi.common.service.ModelHealthService;
import com.moyz.adi.cs.entity.CsBot;
import com.moyz.adi.cs.memory.CsLongTermMemoryService;
import com.moyz.adi.cs.service.CsBotService;
import com.moyz.adi.cs.tool.CsToolDescriptor;
import com.moyz.adi.cs.tool.CsToolRegistry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.apache.commons.lang3.StringUtils;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * B 端 AI 客服核心引擎运维端点（工具注册表查看、机器人专属口径指令 CRUD、可选模型清单、知识库一键向量重建）。
 */
@Tag(name = "管理端-AI客服引擎与口径工具 | Admin CS AI Engine")
@Validated
@RestController
@RequestMapping("/admin/cs")
@RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})
public class AdminCsEngineController {

    @Resource
    private CsToolRegistry csToolRegistry;

    @Resource
    private CsBotService csBotService;

    @Resource
    private CsLongTermMemoryService csLongTermMemoryService;

    @Resource
    private CharacterMemoryInstructionService characterMemoryInstructionService;

    @Resource
    private KnowledgeBaseService knowledgeBaseService;

    @Resource
    private AiModelService aiModelService;

    @Resource
    private ModelHealthService modelHealthService;

    @Operation(summary = "查询内置电商系统级工具清单 | List built-in system-level e-commerce tools")
    @GetMapping("/tools")
    public List<CsToolDescriptor> listSystemTools() {
        return csToolRegistry.listAll();
    }

    @Operation(summary = "查询运营端可选 AI 模型清单（脱敏，不含密钥配置） | List selectable AI models for ops")
    @GetMapping("/models")
    public List<CsSelectableModelResp> listSelectableModels(
            @RequestParam(required = false) String type,
            @RequestParam(defaultValue = "true") Boolean onlyEnabled) {
        List<AiModel> models = aiModelService.lambdaQuery()
                .eq(AiModel::getIsDeleted, false)
                .eq(Boolean.TRUE.equals(onlyEnabled), AiModel::getIsEnable, true)
                .orderByAsc(AiModel::getPlatform)
                .orderByAsc(AiModel::getName)
                .list();
        Map<String, ModelHealthService.HealthCheckResult> healthMap = modelHealthService != null
                ? modelHealthService.getAllStatuses()
                : Map.of();
        String filterType = StringUtils.isBlank(type) ? "" : type.trim().toLowerCase(Locale.ROOT);
        return models.stream()
                .filter(model -> matchesModelType(model, filterType))
                .map(model -> toSelectableModelResp(model, healthMap.get(model.getName())))
                .toList();
    }

    @Operation(summary = "查询机器人客服口径指令列表 | List bot-scoped script instructions")
    @GetMapping("/bots/{botUuid}/instructions")
    public List<BotInstructionResp> listBotInstructions(@PathVariable String botUuid) {
        CsBot bot = requireBot(botUuid);
        return characterMemoryInstructionService.listForInjection(MemoryScope.ofBot(bot.getId()))
                .stream()
                .map(row -> toInstructionResp(bot.getUuid(), row))
                .toList();
    }

    @Operation(summary = "新增机器人客服口径指令 | Add a bot-scoped script instruction")
    @PostMapping("/bots/{botUuid}/instructions")
    public BotInstructionResp addBotInstruction(@PathVariable String botUuid,
                                                @Valid @RequestBody BotInstructionCreateReq req) {
        CsBot bot = requireBot(botUuid);
        Long operatorId = ThreadContext.getCurrentUser() != null ? ThreadContext.getCurrentUser().getId() : -1L;
        CharacterMemoryInstruction saved = csLongTermMemoryService.saveBotInstruction(bot.getId(), operatorId, req.getContent());
        return toInstructionResp(bot.getUuid(), saved);
    }

    @Operation(summary = "编辑机器人客服口径指令 | Update a bot-scoped script instruction")
    @PostMapping("/bots/{botUuid}/instructions/{instructionUuid}/update")
    public BotInstructionResp updateBotInstruction(@PathVariable String botUuid,
                                                   @PathVariable String instructionUuid,
                                                   @Valid @RequestBody BotInstructionCreateReq req) {
        CsBot bot = requireBot(botUuid);
        Long operatorId = ThreadContext.getCurrentUser() != null ? ThreadContext.getCurrentUser().getId() : -1L;
        CharacterMemoryInstruction updated = csLongTermMemoryService.updateBotInstruction(
                bot.getId(), instructionUuid, operatorId, req.getContent());
        return toInstructionResp(bot.getUuid(), updated);
    }

    @Operation(summary = "删除机器人客服口径指令 | Delete a bot-scoped script instruction")
    @PostMapping("/bots/{botUuid}/instructions/{instructionUuid}/del")
    public boolean deleteBotInstruction(@PathVariable String botUuid,
                                        @PathVariable String instructionUuid) {
        CsBot bot = requireBot(botUuid);
        return csLongTermMemoryService.deleteBotInstruction(bot.getId(), instructionUuid);
    }

    @Operation(summary = "一键触发知识库向量重建（如种子 FAQ 知识库向量化） | Trigger KB embedding rebuild")
    @PostMapping("/kb/{kbUuid}/reindex")
    public boolean reindexKnowledgeBase(@PathVariable String kbUuid) {
        return knowledgeBaseService.rebuild(kbUuid, AdiConstant.DOC_INDEX_TYPE_EMBEDDING);
    }

    private boolean matchesModelType(AiModel model, String filterType) {
        if (StringUtils.isBlank(filterType) || "all".equals(filterType)) {
            return true;
        }
        String modelType = StringUtils.defaultString(model.getType()).trim().toLowerCase(Locale.ROOT);
        if ("chat".equals(filterType)) {
            return AdiConstant.ModelType.TEXT.equalsIgnoreCase(modelType)
                    || AdiConstant.ModelType.VISION.equalsIgnoreCase(modelType);
        }
        if (AdiConstant.ModelType.VISION.equalsIgnoreCase(filterType)) {
            return isVisionCapable(model);
        }
        return filterType.equals(modelType);
    }

    private boolean isVisionCapable(AiModel model) {
        String modelType = StringUtils.defaultString(model.getType()).trim().toLowerCase(Locale.ROOT);
        if (AdiConstant.ModelType.VISION.equalsIgnoreCase(modelType)) {
            return true;
        }
        String inputTypes = StringUtils.defaultString(model.getInputTypes()).toLowerCase(Locale.ROOT);
        return inputTypes.contains("image");
    }

    private CsSelectableModelResp toSelectableModelResp(AiModel model, ModelHealthService.HealthCheckResult health) {
        CsSelectableModelResp resp = new CsSelectableModelResp();
        resp.setId(model.getId());
        resp.setName(model.getName());
        resp.setTitle(StringUtils.defaultIfBlank(model.getTitle(), model.getName()));
        resp.setType(model.getType());
        resp.setPlatform(model.getPlatform());
        resp.setIsFree(Boolean.TRUE.equals(model.getIsFree()));
        resp.setIsEnable(Boolean.TRUE.equals(model.getIsEnable()));
        resp.setInputTypes(StringUtils.defaultString(model.getInputTypes()));
        resp.setSupportsVision(isVisionCapable(model));
        resp.setIsSupportWebSearch(Boolean.TRUE.equals(model.getIsSupportWebSearch()));
        resp.setIsReasoner(Boolean.TRUE.equals(model.getIsReasoner()));
        if (health != null && health.getStatus() != null) {
            resp.setHealthStatus(health.getStatus().name());
        } else {
            resp.setHealthStatus(ModelHealthStatus.HEALTHY.name());
        }
        return resp;
    }

    private CsBot requireBot(String botUuid) {
        CsBot bot = csBotService.findByUuid(botUuid);
        if (bot == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "客服机器人不存在: " + botUuid);
        }
        return bot;
    }

    private BotInstructionResp toInstructionResp(String botUuid, CharacterMemoryInstruction row) {
        BotInstructionResp resp = new BotInstructionResp();
        resp.setUuid(row.getUuid());
        resp.setBotUuid(botUuid);
        resp.setContent(row.getContent());
        resp.setCreateTime(row.getCreateTime());
        resp.setUpdateTime(row.getUpdateTime());
        return resp;
    }

    @Data
    public static class BotInstructionCreateReq {
        @NotBlank(message = "口径指令内容不能为空")
        private String content;
    }

    @Data
    public static class BotInstructionResp {
        private String uuid;
        private String botUuid;
        private String content;
        private LocalDateTime createTime;
        private LocalDateTime updateTime;
    }

    @Data
    public static class CsSelectableModelResp {
        private Long id;
        private String name;
        private String title;
        private String type;
        private String platform;
        private Boolean isFree;
        private Boolean isEnable;
        private String inputTypes;
        private Boolean supportsVision;
        private Boolean isSupportWebSearch;
        private Boolean isReasoner;
        private String healthStatus;
    }
}
