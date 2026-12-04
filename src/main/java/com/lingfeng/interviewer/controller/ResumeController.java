package com.lingfeng.interviewer.controller;

import com.lingfeng.interviewer.common.Result;
import com.lingfeng.interviewer.dto.ResumeUploadVO;
import com.lingfeng.interviewer.service.ResumeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 简历上传入口。
 *
 * 【教学笔记】
 * 只有一个接口 POST /resume/upload，接收 multipart/form-data。
 * 注意：这里没有任何校验逻辑，文件类型/大小/解析全部在 ResumeServiceImpl 里做。
 *
 * 为什么 Controller 这么薄？
 * 因为“怎么解析、解析失败怎么办”属于业务规则，放在 Service 才能被复用和单测。
 */
@RestController
@RequestMapping("/resume")
@Validated
public class ResumeController {

    @Autowired
    private ResumeService resumeService;

    @PostMapping("/upload")
    public Result<ResumeUploadVO> upload(@RequestParam("file")MultipartFile file){
        return Result.success(resumeService.upload(file));
    }
}
