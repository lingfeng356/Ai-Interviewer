package com.lingfeng.interviewer.config;


import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.MessageConverter;   // 对的
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ 拓扑：交换机、队列、绑定、死信。
 *
 * 【教学笔记 · 为什么用 direct 而不是 topic】
 * 只有一个消费者、一个路由键，direct 足够；topic 是给“按模式分发”的场景。
 *
 * 【教学 · 死信链路】
 * 队列绑定了 x-dead-letter-exchange，
 * 消费者 nack(requeue=false) 后，消息会进 EVALUATE_DLQ，不会无限重回原队列。
 *
 * 【教学 · durable 全开】
 * 交换机、队列都是 durable：Broker 重启后它们还在。
 * 注意：durable 只保证“队列不丢”，消息本身要持久化投递才不丢。
 *
 * 【面试常问】
 * - 消息丢了怎么办？（生产端 publisher-confirm + waitForConfirmsOrDie，失败回滚状态）
 * - 重复投递怎么办？（消费端幂等 + 唯一索引）
 */
@Configuration
public class RabbitMQConfig {

    public static final String EVALUATE_QUEUE = "interview.evaluate.queue";
    public static final String EVALUATE_EXCHANGE = "interview.evaluate.exchange";
    public static final String EVALUATE_ROUTING_KEY = "interview.evaluate";

    /** 死信交换机 / 队列：评分失败的消息进这里，避免无限重回队列 */
    public static final String EVALUATE_DLX = "interview.evaluate.dlx";
    public static final String EVALUATE_DLQ = "interview.evaluate.dlq";
    public static final String EVALUATE_DL_ROUTING_KEY = "interview.evaluate.dead";

    //1.消息转换器
    @Bean
    public MessageConverter messageConverter(){
        return new Jackson2JsonMessageConverter();
    }

    //2.交换机
    @Bean
    public DirectExchange evaluateExchange(){
        return new DirectExchange(EVALUATE_EXCHANGE,true,false);
    }

    //3.队列：绑定死信交换机，处理失败（nack 且不重回队列）的消息会进 DLQ
    @Bean
    public Queue evaluateQueue(){
        return QueueBuilder.durable(EVALUATE_QUEUE)
                .deadLetterExchange(EVALUATE_DLX)
                .deadLetterRoutingKey(EVALUATE_DL_ROUTING_KEY)
                .build();
    }

    //3.1 死信交换机 + 死信队列
    @Bean
    public DirectExchange evaluateDeadLetterExchange(){
        return new DirectExchange(EVALUATE_DLX, true, false);
    }

    @Bean
    public Queue evaluateDeadLetterQueue(){
        return QueueBuilder.durable(EVALUATE_DLQ).build();
    }

    @Bean
    public Binding evaluateDeadLetterBinding(){
        return BindingBuilder.bind(evaluateDeadLetterQueue())
                .to(evaluateDeadLetterExchange())
                .with(EVALUATE_DL_ROUTING_KEY);
    }

    //4.绑定
    @Bean
    public Binding evaluateBinding(){
        return BindingBuilder.bind(evaluateQueue())
                .to(evaluateExchange())
                .with(EVALUATE_ROUTING_KEY);
    }

    //RabbitTemplate手动绑定消息转换器
    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory,
                                         MessageConverter messageConverter){
        RabbitTemplate rabbitTemplate = new RabbitTemplate(connectionFactory);
        rabbitTemplate.setMessageConverter(messageConverter);
        return rabbitTemplate;
    }
}
