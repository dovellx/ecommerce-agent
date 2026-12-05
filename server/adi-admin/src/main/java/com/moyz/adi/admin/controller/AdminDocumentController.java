package com.moyz.adi.admin.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.dto.IndexFailureDto;
import com.moyz.adi.common.dto.KbDocumentAttachmentDto;
import com.moyz.adi.common.dto.KbDocumentBaseEditReq;
import com.moyz.adi.common.dto.KbDocumentDelBatchReq;
import com.moyz.adi.common.dto.KbDocumentDto;
import com.moyz.adi.common.dto.KbDocumentEditReq;
import com.moyz.adi.common.dto.KbDocumentToggleStatusReq;
import com.moyz.adi.common.entity.KbDocument;
import com.moyz.adi.common.enums.SegmentModeEnum;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.service.DocumentQaModeService;
import com.moyz.adi.common.service.IndexTaskService;
import com.moyz.adi.common.service.KbDocumentService;
import com.moyz.adi.common.service.KnowledgeBaseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static com.moyz.adi.common.enums.ErrorEnum.A_DATA_NOT_FOUND;
import static com.moyz.adi.common.enums.ErrorEnum.A_PARAMS_ERROR;

/**
 * Knowledge Base Document Management (Admin & Operator)
 */
@Tag(name = "知识库文档管理 | Knowledge Base Document Management", description = "知识库文档管理 | Knowledge Base Document Management")
@RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})
@RestController
@RequestMapping("/admin/document")
@Validated
public class AdminDocumentController {

    @Resource
    private KbDocumentService kbDocumentService;

    @Resource
    private KnowledgeBaseService knowledgeBaseService;

    @Resource
    private DocumentQaModeService documentQaModeService;

    @Resource
    private IndexTaskService indexTaskService;

    @Operation(summary = "搜索知识库文档 | Search Documents")
    @GetMapping("/search")
    public Page<KbDocumentDto> search(String kbUuid, String keyword,
                                      @NotNull @Min(1) Integer currentPage, @NotNull @Min(1) @Max(100) Integer pageSize) {
        return kbDocumentService.search(kbUuid, keyword, currentPage, pageSize);
    }

    @Operation(summary = "获取文档详情 | Get Document Detail")
    @GetMapping("/info/{uuid}")
    public KbDocument info(@PathVariable String uuid) {
        return kbDocumentService.info(uuid);
    }

    @Operation(summary = "新增或编辑文档正文与分段配置 | Create or Update Document")
    @PostMapping("/saveOrUpdate")
    public KbDocument saveOrUpdate(@RequestBody @Valid KbDocumentEditReq itemEditReq) {
        return kbDocumentService.saveOrUpdate(itemEditReq);
    }

    @Operation(summary = "编辑文档基础信息 | Edit Document Base Info")
    @PostMapping("/edit")
    public boolean edit(@RequestBody @Valid KbDocumentBaseEditReq req) {
        return kbDocumentService.updateBaseInfo(req);
    }

    @Operation(summary = "获取源附件链接 | Get Document Source Attachment")
    @GetMapping("/attachment/{uuid}")
    public KbDocumentAttachmentDto attachment(@PathVariable String uuid) {
        return kbDocumentService.getAttachment(uuid);
    }

    @Operation(summary = "删除文档 | Delete Document")
    @PostMapping("/del/{uuid}")
    public boolean delete(@PathVariable String uuid) {
        return kbDocumentService.softDelete(uuid);
    }

    @Operation(summary = "批量删除文档 | Batch Delete Documents")
    @PostMapping("/del-batch")
    public boolean delBatch(@RequestBody @Valid KbDocumentDelBatchReq req) {
        kbDocumentService.softDeleteBatch(Arrays.asList(req.getUuids()));
        return true;
    }

    @Operation(summary = "启用/禁用文档 | Toggle Document Status")
    @PostMapping("/toggle-status")
    public boolean toggleStatus(@RequestBody @Valid KbDocumentToggleStatusReq req) {
        return kbDocumentService.toggleStatus(req.getUuid(), req.getIsEnabled());
    }

    @Operation(summary = "索引/QA生成失败重试 | Retry Document Indexing")
    @PostMapping("/retryIndex/{uuid}")
    public boolean retryIndex(@PathVariable String uuid) {
        return kbDocumentService.retryIndex(uuid);
    }

    @Operation(summary = "文档级全量重建（embedding / graphical） | Rebuild Document Index")
    @PostMapping("/rebuild/{uuid}")
    public boolean rebuild(@PathVariable String uuid, @RequestParam String indexType) {
        return kbDocumentService.rebuildDoc(uuid, indexType);
    }

    @Operation(summary = "查询文档索引失败详情 | List Document Index Failures")
    @GetMapping("/indexFailures/{uuid}")
    public List<IndexFailureDto> indexFailures(@PathVariable String uuid) {
        kbDocumentService.checkReadPrivilege(uuid);
        return indexTaskService.listDocumentFailures(uuid);
    }

    @Operation(summary = "查询文档是否存在进行中索引任务 | Check Document Index In-Progress")
    @GetMapping("/indexProgress/{uuid}")
    public boolean indexProgress(@PathVariable String uuid) {
        kbDocumentService.checkReadPrivilege(uuid);
        return indexTaskService.hasUnfinishedByDoc(uuid);
    }

    @Operation(summary = "AI 自动生成/重生成 QA 问答对 | AI Auto-Generate QA Pairs")
    @PostMapping("/autoGenerateQa/{uuid}")
    public boolean autoGenerateQa(@PathVariable String uuid) {
        kbDocumentService.checkWritePrivilege(uuid);
        KbDocument doc = kbDocumentService.getEnable(uuid);
        if (null == doc) {
            throw new BaseException(A_DATA_NOT_FOUND);
        }
        if (SegmentModeEnum.QA != doc.getSegmentMode()) {
            throw new BaseException(A_PARAMS_ERROR);
        }
        documentQaModeService.autoGenerateQa(ThreadContext.getCurrentUser(), doc);
        return true;
    }

    @Operation(summary = "向已有 QA 文档追加导入 Excel/CSV 问答对 | Import QA Pairs to Existing Document")
    @PostMapping("/importQa/{uuid}")
    public boolean importQa(@PathVariable String uuid, @RequestParam("file") MultipartFile file) {
        kbDocumentService.checkWritePrivilege(uuid);
        KbDocument doc = kbDocumentService.getEnable(uuid);
        if (null == doc) {
            throw new BaseException(A_DATA_NOT_FOUND);
        }
        if (SegmentModeEnum.QA != doc.getSegmentMode()) {
            throw new BaseException(A_PARAMS_ERROR);
        }
        documentQaModeService.importQaToDocument(doc, file);
        return true;
    }

    @Operation(summary = "上传 Excel/CSV 批量导入生成新 QA 文档 | Upload QA File as New Document")
    @PostMapping("/uploadQa/{kbUuid}")
    public KbDocument uploadQa(@PathVariable String kbUuid, @RequestParam("file") MultipartFile file) {
        return knowledgeBaseService.uploadQa(kbUuid, file);
    }

    @Operation(summary = "下载 QA 导入 CSV 模板 | Download QA Import CSV Template")
    @GetMapping("/qaImportTemplate")
    public ResponseEntity<byte[]> qaImportTemplate() {
        byte[] body = DocumentQaModeService.QA_IMPORT_TEMPLATE_CSV.getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=qa_import_template.csv")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(body);
    }
}
