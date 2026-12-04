package com.lingfeng.interviewer.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lingfeng.interviewer.common.BusinessException;
import com.lingfeng.interviewer.common.StructuredOutputInvoker;
import com.lingfeng.interviewer.config.LlmProviderRegistry;
import com.lingfeng.interviewer.dto.ResumeProfile;
import com.lingfeng.interviewer.dto.ResumeUploadVO;
import com.lingfeng.interviewer.entity.Resume;
import com.lingfeng.interviewer.mapper.ResumeMapper;
import com.lingfeng.interviewer.service.ResumeService;
import lombok.extern.slf4j.Slf4j;
import org.apache.tika.Tika;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.util.UUID;

/**
 * ============================================================
 * ResumeServiceImpl —— 简历上传与解析
 * ============================================================
 *
 * 这个类解决两个问题：
 *   ① PDF 是二进制，模型读不懂 → 先转成纯文本
 *   ② 纯文本太长、太散 → 再抽成结构化画像
 *
 * <pre>
 *  客户端                本类                                 外部依赖
 *  ──────                ────                                 ────────
 *  POST /resume/upload
 *      │
 *      ▼
 *  ① 校验（非空 / .pdf）
 *      │
 *      ▼
 *  ② 建目录 uploads/2026/11/22/
 *      │
 *      ▼
 *  ③ 文件名换成 UUID.pdf
 *      │
 *      ▼
 *  ④ 落盘 ────────────────────────────────► 本地磁盘
 *      │
 *      ▼
 *  ⑤ Tika 抽取纯文本 ─────────────────────► Apache Tika
 *      │
 *      ▼
 *  ⑥ 截断 6000 字 → 调模型抽字段 ──────────► StructuredOutputInvoker → LLM
 *      │
 *      ▼
 *  ⑦ 写 MySQL（全文 + 画像 JSON）─────────► resume 表
 *      │
 *      ▼
 *  ⑧ 返回 { resumeId, fileName, profile }
 * </pre>
 *
 * ============================================================
 * 为什么是"两段式解析"？为什么不把 PDF 直接丢给模型？
 * ============================================================
 * 1. 模型能力：本项目用 DeepSeek 文本模型，没有 PDF 输入通道。
 *    （GPT-4o / Claude 这类多模态模型能读 PDF，但我们没有用）
 * 2. 可检索：纯文本要落库，后续 searchResume 工具按关键词检索它。
 *    PDF 二进制存进去，搜不了。
 * 3. 可降级：模型抽字段失败时，纯文本还在，面试照样能进行。
 *    如果整条链路依赖"模型读 PDF"，模型一挂就全挂。
 *
 * ============================================================
 * 面试常问
 * ============================================================
 * Q: 解析失败为什么不让上传失败？
 * A: 上传是核心能力，画像是增强能力。增强失败不能拖垮核心（错误分类：可降级 vs 不可降级）。
 *
 * Q: 为什么截断 6000 字？
 * A: 简历动辄上万字，全量喂模型既贵又可能超上下文；前 6000 字通常已覆盖基本信息、技能栈和主要项目。
 *
 * Q: 为什么文件名要换成 UUID？
 * A: ① 防重名覆盖；② 防路径穿越（用户传 ../../etc/passwd 也没用，文件名被替换了）。
 *
 * Q: 为什么只校验后缀不校验内容？
 * A: 这是已知不足。a.exe 改名成 a.pdf 也能过，更严的做法是校验文件头魔数（%PDF）或 Content-Type。
 */
@Slf4j
@Service
public class ResumeServiceImpl implements ResumeService {

    /** 文件存储根目录（相对启动目录） */
    private static final String UPLOAD_DIR = "uploads/";

    /**
     * 喂给大模型的简历文本上限。
     *
     * 为什么是 6000：
     * 简历动辄上万字，全丢进去既费 token 也容易超上下文；
     * 前 6000 字一般已经覆盖基本信息、技能栈、主要项目。
     * 注意这是"字符数"，不是 token 数——中文 1 字约等于 1~2 token。
     */
    private static final int MAX_RESUME_CHARS = 6000;

    /**
     * 简历抽取的提示词。
     *
     * 设计重点：
     * 1. "不要编造" —— 大模型很容易把没写的东西脑补出来
     * 2. "字段约束" —— skills 只放技术名词、projects 最多 2 个
     * 3. "不是简历就留空" —— 防止用户传错文件时模型硬凑出内容
     *
     * 注意：格式要求不写在这里。格式由 StructuredOutputInvoker 根据 ResumeProfile
     * 自动生成 JSON Schema 追加到 system prompt，避免"DTO 加了字段、prompt 忘了改"。
     */
    private static final String EXTRACT_PROMPT = """
            你是一个简历信息抽取助手。请从简历文本中提取结构化信息。
            要求：
            1. 只提取简历里明确写了、或能直接推断出来的内容；没有的字段一律留空，绝对不要编造。
            2. skills 只放技术名词（如 Java、Spring Boot、MySQL、Redis），不要放整句话，最多 20 个。
            3. projects 最多取 2 个，每个项目的 description 用一两句话概括候选人具体做了什么。
            4. summary 用一句话概括这位候选人的定位，例如"Java 后端方向的在校生，有两段实习经历"。
            5. 如果这段文本看起来根本不是简历，所有字段都留空。
             """;

    @Autowired
    private ResumeMapper resumeMapper;

    @Autowired
    private LlmProviderRegistry llmProviderRegistry;

    /** 结构化输出调用器：负责让模型吐出能反序列化成 ResumeProfile 的 JSON */
    @Autowired
    private StructuredOutputInvoker structuredOutputInvoker;

    @Autowired
    private ObjectMapper objectMapper;


    //TODO:添加OCR图片识别pdf
    /**
     * 上传入口：校验 → 落盘 → 解析 → 存库 → 返回。
     *
     * 注意这个方法没有 @Transactional：
     * 因为它中间要等一次模型调用（几秒），把数据库事务拉这么长会占着连接。
     * 只有最后一步 insert 需要事务，单条插入本身就是原子的。
     */
    @Override
    public ResumeUploadVO upload(MultipartFile file) {
        // ============================================================
        // ① 校验 / Validate
        // ============================================================
        if(file == null || file.isEmpty()){
            throw new BusinessException("上传文件不能为空");
        }

        // 【为什么只校验后缀】实现最简单，能挡住大多数误传。
        // 【已知不足】伪造扩展名能绕过，更严要校验文件头（%PDF）。
        String originalFileName = file.getOriginalFilename();
        if(originalFileName == null || !originalFileName.toLowerCase().endsWith(".pdf")){
            throw new BusinessException("只支持PDF格式的简历");
        }

        // ============================================================
        // ② 生成目录：uploads/2026/11/22/
        // ============================================================
        // 【为什么要按日期分目录】单目录文件过多时，ls、备份、清理都会很难受。
        String dataPath = LocalDate.now().toString().replace("-","/");
        String dirPath = UPLOAD_DIR + dataPath + "/";
        File dir = new File(dirPath);
        if(!dir.exists()){
            dir.mkdirs();
        }

        // ============================================================
        // ③ 文件名换成 UUID.pdf
        // ============================================================
        // 【两个目的】
        // 1. 防重名覆盖：两个人都传 "简历.pdf" 不会互相覆盖
        // 2. 防路径穿越：用户传 "../../etc/passwd"，文件名被替换后就没用了
        String newFileName = UUID.randomUUID() + ".pdf";
        String filePath = dirPath + newFileName;

        // ============================================================
        // ④ 落盘 / Persist
        // ============================================================
        // 【必须 getAbsoluteFile()】
        // MultipartFile.transferTo 传相对路径时，Servlet 容器会把它解析到「临时目录」下，
        // 而不是项目目录的 uploads/。现象是"明明存了，却找不到"。
        try{
            file.transferTo(new File(filePath).getAbsoluteFile());
        }catch (IOException e){
            throw new BusinessException("文件保存失败:" + e.getMessage());
        }

        String content;

        // ============================================================
        // ⑤ Tika 抽纯文本 / Extract text
        // ============================================================
        // 【为什么用 Tika 而不是 PDFBox】
        // Tika 是"格式无关"的门面：以后要支持 docx、txt，只改校验那一行，解析代码不用动。
        // 【坑】扫描版 PDF 没有文本层，会返回空串——这就是上面 TODO 要加 OCR 的原因。
        try {
            Tika tika = new Tika();
            content = tika.parseToString(new File(filePath).getAbsoluteFile());
        }catch (Exception e){
            throw new BusinessException("PDF解析失败:" + e.getMessage());
        }

        // ============================================================
        // ⑥ 文本 → 结构化画像 / Extract profile
        // ============================================================
        ResumeProfile profile = extractProfile(content);

        // ============================================================
        // ⑦ 存 MySQL / Persist
        // ============================================================
        // 【为什么两份都存】
        // profile：给 prompt 用（省 token、更聚焦）
        // content：给 searchResume 工具按关键词检索用（要原文）
        // 两者用途不同，缺一不可。
        Resume resume = new Resume();
        resume.setFileName(originalFileName);
        resume.setFilePath(filePath);
        resume.setStatus("PARSED");
        resume.setContent(content);
        resume.setProfile(toJson(profile));
        // 记录归属：这样开始面试时才能校验"这份简历是不是当前用户的"（防越权）
        resume.setUserId(StpUtil.getLoginIdAsLong());
        resumeMapper.insert(resume);

        // ============================================================
        // ⑧ 返回 / Respond
        // ============================================================
        ResumeUploadVO vo = new ResumeUploadVO();
        vo.setResumeId(resume.getId());
        vo.setFileName(originalFileName);
        vo.setFilePath(filePath);
        vo.setProfile(profile);

        return vo;
    }

    /**
     * 把简历纯文本交给大模型抽取成结构化画像。
     *
     * 【最重要的设计：解析失败不能让上传失败】
     * 结构化画像只是"锦上添花"——拿不到就退化成只有纯文本，面试照样能进行。
     * 所以这里把异常全吃掉，只记一条日志。
     *
     * 这是"错误分类"的典型应用：
     *   可降级错误（模型格式错、超时、限流）→ 吞掉、降级
     *   不可降级错误（磁盘写失败、数据库插入失败）→ 必须抛
     */
    private ResumeProfile extractProfile(String content) {
        // 空文本（扫描件/空 PDF）直接跳过，省一次模型调用
        if (content == null || content.isBlank()) {
            return null;
        }

        // 【截断】简历太长先截断，避免 token 爆掉
        String text = content.length() > MAX_RESUME_CHARS
                ? content.substring(0, MAX_RESUME_CHARS)
                : content;

        try {
            // StructuredOutputInvoker 内部已经做了：
            //   JSON Schema 约束 + 3 次错误回灌重试 + 防提示词注入
            // 这里只负责"选模型 + 传提示词 + 指定目标类型"。
            return structuredOutputInvoker.invoke(
                    llmProviderRegistry.getDefault(),
                    EXTRACT_PROMPT,
                    text,
                    ResumeProfile.class
            );
        } catch (Exception e) {
            // 降级：记一条 warn，返回 null，上传继续
            log.warn("简历结构化解析失败，本次上传降级为纯文本模式, 文本长度={}", text.length(), e);
            return null;
        }
    }

    /**
     * 把画像对象序列化成 JSON 存库；为空就存 null。
     *
     * 【为什么用 String 存而不是 JSON 列】
     * MySQL 5.7+ 支持 JSON 类型，但这里只是"存起来给后面读"，
     * 用 text 更简单，也不用担心驱动对 JSON 类型的兼容问题。
     */
    private String toJson(ResumeProfile profile) {
        if (profile == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(profile);
        } catch (Exception e) {
            // 序列化失败也不影响上传：profile 存 null，content 还在
            log.warn("简历画像序列化失败", e);
            return null;
        }
    }
}
