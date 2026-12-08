package com.yunshan.shop.controller;

import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.result.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 菜品图片上传（红线：图片本地存储，不接对象存储）。
 *
 * <p>四道防线：
 * <ol>
 *   <li>只认白名单扩展名（jpg/jpeg/png/webp）；</li>
 *   <li>只认 `image/*` 的 content-type，挡住改扩展名的脚本；</li>
 *   <li>文件名重新生成（UUID），绝不使用客户端文件名——那是路径穿越的入口；</li>
 *   <li>按 年-月 分目录，单目录文件数不失控。</li>
 * </ol>
 */
@RestController
@RequestMapping("/api/shop/upload")
public class ShopUploadController {

    private static final Logger log = LoggerFactory.getLogger(ShopUploadController.class);

    private static final List<String> ALLOWED_EXT = Arrays.asList("jpg", "jpeg", "png", "webp");
    private static final long MAX_SIZE = 5L * 1024 * 1024;
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final String uploadDir;
    private final String baseUrl;

    public ShopUploadController(@Value("${yunshan.image.upload-dir:./uploads}") String uploadDir,
                                @Value("${yunshan.image.base-url:/images}") String baseUrl) {
        this.uploadDir = uploadDir;
        this.baseUrl = baseUrl;
    }

    @PostMapping
    public Result<Map<String, Object>> upload(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请选择要上传的图片");
        }
        if (file.getSize() > MAX_SIZE) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "图片不能超过 5 MB");
        }
        String contentType = file.getContentType();
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("image/")) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "只支持图片文件");
        }
        String ext = extensionOf(file.getOriginalFilename());
        if (!ALLOWED_EXT.contains(ext)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "只支持 jpg / png / webp 格式");
        }

        String month = LocalDate.now().format(MONTH);
        String filename = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        File dir = new File(uploadDir, "dish/" + month);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new BusinessException(ErrorCode.SERVER_ERROR, "图片目录创建失败");
        }
        File target = new File(dir, filename);
        try (InputStream in = file.getInputStream()) {
            Files.copy(in, target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.error("图片保存失败", e);
            throw new BusinessException(ErrorCode.SERVER_ERROR, "图片保存失败，请重试");
        }

        String path = baseUrl + "/dish/" + month + "/" + filename;
        log.info("上传图片 {} bytes → {}", file.getSize(), path);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("url", path);
        data.put("size", file.getSize());
        return Result.ok(data);
    }

    private String extensionOf(String original) {
        if (original == null) {
            return "";
        }
        int dot = original.lastIndexOf('.');
        if (dot < 0 || dot == original.length() - 1) {
            return "";
        }
        return original.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
