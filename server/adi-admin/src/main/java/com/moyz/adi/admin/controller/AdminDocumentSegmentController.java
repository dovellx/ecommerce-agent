package com.moyz.adi.admin.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.dto.DocumentSegmentChildChunkEditReq;
import com.moyz.adi.common.dto.DocumentSegmentChildChunkRegenerateReq;
import com.moyz.adi.common.dto.DocumentSegmentDto;
import com.moyz.adi.common.dto.DocumentSegmentEditReq;
import com.moyz.adi.common.dto.DocumentSegmentQuestionEditReq;
import com.moyz.adi.common.dto.DocumentSegmentToggleStatusReq;
import com.moyz.adi.common.dto.QaPairEditReq;
import com.moyz.adi.common.entity.DocumentSegment;
import com.moyz.adi.common.entity.DocumentSegmentChildChunk;
import com.moyz.adi.common.entity.DocumentSegmentQuestion;
import com.moyz.adi.common.entity.KbDocument;
import com.moyz.adi.common.entity.KnowledgeBase;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.service.DocumentSegmentManageService;
import com.moyz.adi.common.service.KbDocumentService;
import com.moyz.adi.common.service.KnowledgeBaseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import static com.moyz.adi.common.enums.ErrorEnum.A_DATA_NOT_FOUND;

/**
 * 管理端知识库文档分段、QA 问答对与父子块管理（ADMIN / OPERATOR）
 */
@Tag(name = "知识库分段与QA管理 | Admin Document Segment & QA Management")
@RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})
@RestController
@RequestMapping("/admin/document-segment")
@Validated
public class AdminDocumentSegmentController {

    @Resource
    private DocumentSegmentManageService documentSegmentManageService;

    @Resource
    private KbDocumentService kbDocumentService;

    @Resource
    private KnowledgeBaseService knowledgeBaseService;

    @Operation(summary = "分页查询文档分段列表 | List Document Segments")
    @GetMapping("/list/{docUuid}")
    public Page<DocumentSegmentDto> list(@PathVariable String docUuid,
                                         @NotNull @Min(1) Integer currentPage,
                                         @NotNull @Min(1) Integer pageSize) {
        kbDocumentService.checkReadPrivilege(docUuid);
        return documentSegmentManageService.list(docUuid, currentPage, pageSize);
    }

    @Operation(summary = "新增或编辑主段内容 | Save or Update Segment")
    @PostMapping("/saveOrUpdate")
    public boolean saveOrUpdate(@RequestBody @Validated DocumentSegmentEditReq req) {
        kbDocumentService.checkWritePrivilege(req.getDocUuid());
        return documentSegmentManageService.editSegment(req);
    }

    @Operation(summary = "新增或编辑 QA 问题 | Save or Update QA Question")
    @PostMapping("/question/saveOrUpdate")
    public DocumentSegmentQuestion saveOrUpdateQuestion(@RequestBody @Validated DocumentSegmentQuestionEditReq req) {
        kbDocumentService.checkWritePrivilege(req.getDocUuid());
        KbDocument doc = requireEnableDoc(req.getDocUuid());
        KnowledgeBase kb = knowledgeBaseService.getOrThrow(doc.getKbUuid());
        return documentSegmentManageService.saveOrUpdateQuestion(doc, kb, req);
    }

    @Operation(summary = "编辑 QA 问答对（答案+全部问法） | Save or Update QA Pair")
    @PostMapping("/qaPair/saveOrUpdate")
    public boolean saveOrUpdateQaPair(@RequestBody @Validated QaPairEditReq req) {
        kbDocumentService.checkWritePrivilege(req.getDocUuid());
        KbDocument doc = requireEnableDoc(req.getDocUuid());
        KnowledgeBase kb = knowledgeBaseService.getOrThrow(doc.getKbUuid());
        return documentSegmentManageService.editQaPair(doc, kb, req);
    }

    @Operation(summary = "新增或编辑父子模式子块 | Save or Update Child Chunk")
    @PostMapping("/child/saveOrUpdate")
    public DocumentSegmentChildChunk saveOrUpdateChild(@RequestBody @Validated DocumentSegmentChildChunkEditReq req) {
        kbDocumentService.checkWritePrivilege(req.getDocUuid());
        KbDocument doc = requireEnableDoc(req.getDocUuid());
        KnowledgeBase kb = knowledgeBaseService.getOrThrow(doc.getKbUuid());
        return documentSegmentManageService.saveOrUpdateChildChunk(doc, kb, req);
    }

    @Operation(summary = "按当前父段重新切分子块并重建向量 | Regenerate Child Chunks")
    @PostMapping("/child/regenerate")
    public boolean regenerateChild(@RequestBody @Validated DocumentSegmentChildChunkRegenerateReq req) {
        kbDocumentService.checkWritePrivilege(req.getDocUuid());
        KbDocument doc = requireEnableDoc(req.getDocUuid());
        KnowledgeBase kb = knowledgeBaseService.getOrThrow(doc.getKbUuid());
        return documentSegmentManageService.regenerateChildChunks(doc, kb, req);
    }

    @Operation(summary = "修复分段向量漂移 | Repair Segment Vector")
    @PostMapping("/repairVector/{uuid}")
    public boolean repairVector(@PathVariable @NotBlank String uuid) {
        assertWritePrivilegeBySegment(uuid);
        return documentSegmentManageService.repairSegmentVector(uuid);
    }

    @Operation(summary = "删除分段 | Delete Segment")
    @PostMapping("/del/{uuid}")
    public boolean del(@PathVariable @NotBlank String uuid) {
        assertWritePrivilegeBySegment(uuid);
        return documentSegmentManageService.deleteSegment(uuid);
    }

    @Operation(summary = "启停分段 | Toggle Segment Status")
    @PostMapping("/toggle-status")
    public boolean toggleStatus(@RequestBody @Validated DocumentSegmentToggleStatusReq req) {
        assertWritePrivilegeBySegment(req.getUuid());
        return documentSegmentManageService.toggleStatus(req.getUuid(), req.getIsEnabled());
    }

    @Operation(summary = "删除 QA 问题 | Delete QA Question")
    @PostMapping("/question/del/{uuid}")
    public boolean delQuestion(@PathVariable @NotBlank String uuid) {
        assertWritePrivilegeByQuestion(uuid);
        return documentSegmentManageService.deleteQuestion(uuid);
    }

    @Operation(summary = "删除子块 | Delete Child Chunk")
    @PostMapping("/child/del/{uuid}")
    public boolean delChild(@PathVariable @NotBlank String uuid) {
        assertWritePrivilegeByChild(uuid);
        return documentSegmentManageService.deleteChildChunk(uuid);
    }

    private KbDocument requireEnableDoc(String docUuid) {
        KbDocument doc = kbDocumentService.getEnable(docUuid);
        if (doc == null) {
            throw new BaseException(A_DATA_NOT_FOUND);
        }
        return doc;
    }

    private void assertWritePrivilegeBySegment(String uuid) {
        DocumentSegment segment = documentSegmentManageService.getDocumentByUuid(uuid);
        kbDocumentService.checkWritePrivilege(segment.getDocUuid());
    }

    private void assertWritePrivilegeByQuestion(String uuid) {
        DocumentSegmentQuestion question = documentSegmentManageService.getQuestionByUuid(uuid);
        kbDocumentService.checkWritePrivilege(question.getDocUuid());
    }

    private void assertWritePrivilegeByChild(String uuid) {
        DocumentSegmentChildChunk child = documentSegmentManageService.getChildByUuid(uuid);
        kbDocumentService.checkWritePrivilege(child.getDocUuid());
    }
}
