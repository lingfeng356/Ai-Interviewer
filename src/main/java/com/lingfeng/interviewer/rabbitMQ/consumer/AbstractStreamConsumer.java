package com.lingfeng.interviewer.rabbitMQ.consumer;

/**
 * 消费者的抽象模板：子类只实现 handle(消息)。
 *
 * 【教学笔记 · 模板方法模式】
 * 把“收到消息后怎么处理”留给子类，
 * 公共部分（比如日志、异常兜底、类型转换）可以收在父类，避免重复。
 *
 * 本项目只有评分消费者继承了它，所以这里的公共逻辑很薄——
 * 但这层抽象的价值是“以后加第二个消费者时不用从零写”。
 */
public abstract class AbstractStreamConsumer<T> {

    protected abstract void handle(T message);
}
