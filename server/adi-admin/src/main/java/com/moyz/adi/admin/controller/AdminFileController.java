package com.moyz.adi.admin.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.dto.FileCleanupDto;
import com.moyz.adi.common.dto.FileSearchReq;
import com.moyz.adi.common.entity.AdiFile;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.file.FileOperatorContext;
import com.moyz.adi.common.service.FileGcService;
import com.moyz.adi.common.service.FileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashMap;
import java.util.Map;

/**
 * File cleanup (ADMIN only) & operational uploads (ADMIN / OPERATOR)
 */
@Tag(name = "文件管理与清理 | File Management & Cleanup", description = "文件清理与运营上传 | File Cleanup & Operational Uploads")
@RequireRoles(UserRoleEnum.ADMIN)
@RestController
@RequestMapping("/admin/file")
@Validated
public class AdminFileController {

    @Resource
    private FileGcService fileGcService;

    @Resource
    private FileService fileService;

    @Operation(summary = "搜索无引用文件 | Search Unreferenced Files")
    @PostMapping("/search")
    public Page<FileCleanupDto> search(@RequestBody FileSearchReq req,
                                       @NotNull @Min(1) Integer currentPage,
                                       @NotNull @Min(10) Integer pageSize) {
        return fileGcService.search(currentPage, pageSize, req.getName(), req.getUserName());
    }

    @Operation(summary = "删除无引用文件 | Delete Unreferenced File")
    @PostMapping("/del/{uuid}")
    public boolean del(@PathVariable String uuid) {
        fileGcService.deleteForCleanup(uuid);
        return true;
    }

    @Operation(summary = "上传文件（工作流试运行等） | Upload File for Ops")
    @RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})
    @PostMapping(path = "/upload", headers = "content-type=multipart/form-data", produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, String> upload(@RequestPart(value = "file") MultipartFile file) {
        AdiFile adiFile = fileService.saveFile(file, false);
        Map<String, String> result = new HashMap<>();
        result.put("uuid", adiFile.getUuid());
        result.put("url", FileOperatorContext.getFileUrl(adiFile));
        return result;
    }

    @Operation(summary = "上传图片（机器人头像等） | Upload Image for Ops")
    @RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})
    @PostMapping(path = "/image/upload", headers = "content-type=multipart/form-data", produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, String> imageUpload(@RequestPart(value = "file") MultipartFile file) {
        AdiFile adiFile = fileService.saveFile(file, true);
        Map<String, String> result = new HashMap<>();
        result.put("uuid", adiFile.getUuid());
        result.put("url", FileOperatorContext.getFileUrl(adiFile));
        return result;
    }
}
