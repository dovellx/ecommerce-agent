package com.moyz.adi.admin.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.dto.KbDocumentIndexBatchReq;
import com.moyz.adi.common.dto.KbEditReq;
import com.moyz.adi.common.dto.KbInfoResp;
import com.moyz.adi.common.dto.KbSearchReq;
import com.moyz.adi.common.entity.AdiFile;
import com.moyz.adi.common.entity.KnowledgeBase;
import com.moyz.adi.common.enums.SegmentModeEnum;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.service.KnowledgeBaseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Knowledge Base Management (Admin & Operator)
 */
@Tag(name = "知识库管理 | Knowledge Base Management", description = "知识库管理 | Knowledge Base Management")
@RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})
@RestController
@RequestMapping("/admin/kb")
@Validated
public class AdminKbController {

    @Resource
    private KnowledgeBaseService knowledgeBaseService;

    @Operation(summary = "搜索知识库 | Search Knowledge Bases")
    @PostMapping("/search")
    public Page<KbInfoResp> search(@RequestBody(required = false) KbSearchReq kbSearchReq,
                                   @RequestParam(defaultValue = "1") @NotNull @Min(1) Integer currentPage,
                                   @RequestParam(defaultValue = "10") @NotNull @Min(1) Integer pageSize) {
        return knowledgeBaseService.search(kbSearchReq != null ? kbSearchReq : new KbSearchReq(), currentPage, pageSize);
    }

    @Operation(summary = "知识库详情 | Get Knowledge Base Info")
    @GetMapping("/info/{uuid}")
    public KnowledgeBase info(@PathVariable String uuid) {
        knowledgeBaseService.checkReadPrivilege(uuid);
        return knowledgeBaseService.getOrThrow(uuid);
    }

    @Operation(summary = "新增或编辑知识库 | Create or Update Knowledge Base")
    @PostMapping("/saveOrUpdate")
    public KnowledgeBase saveOrUpdate(@RequestBody @Valid KbEditReq kbEditReq) {
        return knowledgeBaseService.saveOrUpdate(kbEditReq);
    }

    @Operation(summary = "编辑知识库（兼容接口） | Edit Knowledge Base")
    @PostMapping("/edit")
    public boolean edit(@RequestBody @Valid KbEditReq kbEditReq) {
        knowledgeBaseService.saveOrUpdate(kbEditReq);
        return true;
    }

    @Operation(summary = "删除知识库 | Delete Knowledge Base")
    @PostMapping("/del/{uuid}")
    public boolean delete(@PathVariable String uuid) {
        return knowledgeBaseService.softDelete(uuid);
    }

    @Operation(summary = "上传单个文档并解析索引 | Upload and Index Document")
    @PostMapping(path = "/upload/{uuid}", headers = "content-type=multipart/form-data", produces = MediaType.APPLICATION_JSON_VALUE)
    public AdiFile upload(@PathVariable String uuid,
                          @RequestParam(value = "indexAfterUpload", defaultValue = "true") Boolean indexAfterUpload,
                          @RequestParam(defaultValue = "") String indexTypes,
                          @RequestParam(value = "segmentMode", required = false) SegmentModeEnum segmentMode,
                          @RequestParam(value = "childMaxChunkSize", required = false) Integer childMaxChunkSize,
                          @RequestParam("file") MultipartFile doc) {
        List<String> indexTypeList = Arrays.stream(indexTypes.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
        return knowledgeBaseService.uploadDoc(uuid, indexAfterUpload, doc, indexTypeList, segmentMode, childMaxChunkSize);
    }

    @Operation(summary = "批量上传文档 | Batch Upload Documents")
    @PostMapping(path = "/uploadDocs/{uuid}", headers = "content-type=multipart/form-data", produces = MediaType.APPLICATION_JSON_VALUE)
    public boolean uploadDocs(@PathVariable String uuid,
                              @RequestParam(value = "indexAfterUpload", defaultValue = "true") Boolean indexAfterUpload,
                              @RequestParam(defaultValue = "") String indexTypes,
                              @RequestParam("files") MultipartFile[] docs) {
        List<String> indexTypeList = Arrays.stream(indexTypes.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
        knowledgeBaseService.uploadDocs(uuid, indexAfterUpload, docs, indexTypeList);
        return true;
    }

    @Operation(summary = "索引整个知识库 | Index Entire Knowledge Base")
    @PostMapping("/indexing/{uuid}")
    public boolean indexing(@PathVariable String uuid, @RequestParam(defaultValue = "") String indexTypes) {
        List<String> indexTypeList = Arrays.stream(indexTypes.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
        return knowledgeBaseService.indexing(uuid, indexTypeList);
    }

    @Operation(summary = "库级全量重建（embedding / graphical） | Rebuild Knowledge Base Index")
    @PostMapping("/rebuild/{uuid}")
    public boolean rebuild(@PathVariable String uuid, @RequestParam String indexType) {
        return knowledgeBaseService.rebuild(uuid, indexType);
    }

    @Operation(summary = "批量索引文档 | Batch Index Documents")
    @PostMapping("/item/indexing-list")
    public boolean indexItems(@RequestBody @Valid KbDocumentIndexBatchReq req) {
        return knowledgeBaseService.indexItems(List.of(req.getUuids()), List.of(req.getIndexTypes()));
    }

    @Operation(summary = "检查索引任务是否结束 | Check Indexing Finish Status")
    @GetMapping("/indexing/check")
    public boolean checkIndex(@RequestParam(required = false) String kbUuid) {
        return knowledgeBaseService.checkIndexIsFinish(kbUuid);
    }
}
