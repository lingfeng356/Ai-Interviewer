package com.lingfeng.interviewer.questionbank;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 题库文件的顶层结构（对应 resources/question-bank/java-backend.json）。
 */
@Data
@NoArgsConstructor
/**
 * 题库文件的内存模型（对应 resources/question-bank/java-backend.json）。
 *
 * 【教学笔记】
 * 一个 QuestionBank 里有多个分类（并发/MySQL/JVM/Spring/Redis…），
 * 每个分类下有若干 QuestionItem（题干、难度、知识点、答题要点）。
 * 加载后整棵结构常驻内存，检索时只做字符串匹配，不碰数据库。
 */
public class QuestionBank {

    private int version;

    /** 数据来源说明，仅作标注，不参与检索 */
    private String note;

    private List<QuestionItem> questions;
}
