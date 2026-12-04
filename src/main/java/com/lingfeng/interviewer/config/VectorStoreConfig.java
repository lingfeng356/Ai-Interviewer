package com.lingfeng.interviewer.config;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * 向量库（pgvector）配置。
 *
 * 【教学笔记 · 为什么单独建一个数据源】
 * 业务数据在 MySQL，向量数据在 PostgreSQL，两套库互不影响。
 * 如果共用 Spring 默认数据源，pgvector 的初始化会把 MySQL 的连接搞乱。
 *
 * 【三个参数决定检索行为】
 * dimensions：必须和 embedding 模型输出维度一致，否则写入直接报错
 * distanceType：COSINE_DISTANCE（余弦距离，文本向量最常用）
 * indexType：HNSW（图索引，查询快、无需训练；IVFFlat 要调 nlist/probes）
 *
 * initializeSchema(true)：首次启动自动建 vector 扩展和 vector_store 表。
 *
 * 【面试常问】
 * - 为什么 HNSW？（数据量不大但要低延迟；IVFFlat 召回依赖聚类质量）
 * - 换 embedding 模型会怎样？（维度变了要重建表，否则写入失败）
 */
@Configuration
public class VectorStoreConfig {

    @Autowired
    private VectorStoreProperties properties;

    /**
     * 向量库用的是独立的 PostgreSQL 数据源 ——
     * 业务数据在 MySQL，向量数据在 PG，两者互不影响。
     *
     * 连接信息全部来自 application.yml 的 vector-store.* ，
     * 换环境只改配置，不用动代码。
     */
    @Bean
    public PgVectorStore pgVectorStore(EmbeddingModel embeddingModel) {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.postgresql.Driver");
        dataSource.setUrl(properties.getUrl());
        dataSource.setUsername(properties.getUsername());
        dataSource.setPassword(properties.getPassword());

        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);

        return PgVectorStore.builder(jdbcTemplate, embeddingModel)
                // 维度必须和 embedding 模型一致，否则写入会报错
                .dimensions(properties.getDimensions())
                .distanceType(PgVectorStore.PgDistanceType.COSINE_DISTANCE)
                .indexType(PgVectorStore.PgIndexType.HNSW)
                // 首次启动会自动建 vector 扩展和 vector_store 表
                .initializeSchema(properties.isInitializeSchema())
                .build();
    }
}
