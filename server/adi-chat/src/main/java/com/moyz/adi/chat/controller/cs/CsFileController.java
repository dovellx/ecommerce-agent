package com.moyz.adi.chat.controller.cs;

import com.moyz.adi.common.cosntant.AdiConstant;
import com.moyz.adi.common.entity.AdiFile;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.helper.AsrModelContext;
import com.moyz.adi.common.service.FileService;
import com.moyz.adi.common.util.UrlUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.hibernate.validator.constraints.Length;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.Map;

import static com.moyz.adi.common.enums.ErrorEnum.A_FILE_NOT_EXIST;

/**
 * C 端买家聊天图片与轻量语音附件上传与访问接口（隔离于员工 FileController）。
 */
@Slf4j
@Tag(name = "C端客服附件上传 | CS Customer Media Upload")
@Validated
@RestController
@RequestMapping("/cs/api/files")
public class CsFileController {

    private static final String CACHE_TIME = "public, max-age=86400";

    @Resource
    private FileService fileService;

    @Operation(summary = "买家上传图片（破损商品/快递面单等） | Upload buyer image")
    @PostMapping(path = "/image/upload", headers = "content-type=multipart/form-data", produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, String> uploadImage(@RequestPart("file") MultipartFile file) {
        AdiFile saved = fileService.saveFileForOwner(file, true, 0L);
        fileService.attachRef(saved.getUuid());
        Map<String, String> resp = new LinkedHashMap<>();
        resp.put("uuid", saved.getUuid());
        resp.put("url", "/cs/api/files/public/" + saved.getUuid() + "." + saved.getExt());
        return resp;
    }

    @Operation(summary = "买家上传语音/附件并尝试 ASR 转写 | Upload buyer audio/file with optional ASR")
    @PostMapping(path = "/upload", headers = "content-type=multipart/form-data", produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, String> uploadFile(@RequestPart("file") MultipartFile file) {
        AdiFile saved = fileService.saveFileForOwner(file, false, 0L);
        fileService.attachRef(saved.getUuid());
        String transcript = "";
        String ext = StringUtils.lowerCase(StringUtils.defaultString(saved.getExt()));
        if (ext.equals("wav") || ext.equals("mp3") || ext.equals("m4a") || ext.equals("ogg")) {
            try {
                String text = new AsrModelContext().audioToText(saved.getPath());
                if (StringUtils.isNotBlank(text)) {
                    transcript = text.trim();
                }
            } catch (Exception e) {
                log.debug("Optional ASR transcription skipped for audio {}: {}", saved.getUuid(), e.getMessage());
            }
        }
        Map<String, String> resp = new LinkedHashMap<>();
        resp.put("uuid", saved.getUuid());
        resp.put("url", "/cs/api/files/public/" + saved.getUuid() + "." + saved.getExt());
        resp.put("transcript", transcript);
        return resp;
    }

    @Operation(summary = "读取客服聊天图片/音频附件（32位不可猜测UUIDv7） | Serve CS media attachment")
    @GetMapping("/public/{uuidWithExt}")
    public ResponseEntity<org.springframework.core.io.Resource> servePublicMedia(
            @Length(min = 32) @PathVariable String uuidWithExt,
            HttpServletResponse response) {
        String uuid = UrlUtil.getUuid(uuidWithExt);
        AdiFile adiFile = fileService.lambdaQuery()
                .eq(AdiFile::getUuid, uuid)
                .eq(AdiFile::getIsDeleted, false)
                .one();
        if (adiFile == null) {
            throw new BaseException(A_FILE_NOT_EXIST);
        }
        byte[] bytes = fileService.readFileBytes(adiFile);
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.CACHE_CONTROL, CACHE_TIME);
        headers.setContentType(resolveMediaType(adiFile.getExt()));
        return new ResponseEntity<>(new ByteArrayResource(bytes), headers, HttpStatus.OK);
    }

    private MediaType resolveMediaType(String ext) {
        String lower = StringUtils.lowerCase(StringUtils.defaultString(ext));
        if ("png".equals(lower)) return MediaType.IMAGE_PNG;
        if ("jpg".equals(lower) || "jpeg".equals(lower)) return MediaType.IMAGE_JPEG;
        if ("gif".equals(lower)) return MediaType.IMAGE_GIF;
        if ("webp".equals(lower)) return MediaType.parseMediaType("image/webp");
        if ("wav".equals(lower)) return MediaType.parseMediaType("audio/wav");
        if ("mp3".equals(lower)) return MediaType.parseMediaType("audio/mpeg");
        if (AdiConstant.IMAGE_EXTENSIONS.contains(lower)) return MediaType.IMAGE_PNG;
        return MediaType.APPLICATION_OCTET_STREAM;
    }
}
