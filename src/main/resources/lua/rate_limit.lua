-- 滑动窗口限流
-- KEYS[1]: 限流 key
-- ARGV[1]: 窗口大小（毫秒）
-- ARGV[2]: 最大请求数
-- ARGV[3]: 当前时间戳（毫秒）
-- ARGV[4]: 本次请求的唯一 id
--
-- 为什么 member 不能直接用时间戳：
-- ZSET 的 member 是唯一的，同一毫秒进来的多个请求会被当成同一个成员，
-- zadd 变成"更新分数"而不是"新增一条"，zcard 就会少算，限流会被突破。
local key = KEYS[1]
local window = tonumber(ARGV[1])
local limit = tonumber(ARGV[2])
local now = tonumber(ARGV[3])
local requestId = ARGV[4]

-- 删除窗口外的记录
redis.call('zremrangebyscore', key, 0, now - window)
-- 统计窗口内数量
local count = redis.call('zcard', key)
if count >= limit then
    return 0
end
-- 加入当前请求（score 用时间戳，member 用唯一 id）
redis.call('zadd', key, now, requestId)
redis.call('expire', key, window / 1000 + 1)
return count + 1
