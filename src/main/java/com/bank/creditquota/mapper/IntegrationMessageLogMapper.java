package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.IntegrationMessageLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 入站集成消息幂等日志 Mapper（t_integration_message_log）。
 */
@Mapper
public interface IntegrationMessageLogMapper {

    int insert(IntegrationMessageLog record);

    int updateProcessResult(IntegrationMessageLog record);

    IntegrationMessageLog selectBySourceAndEventId(@Param("sourceSystem") String sourceSystem,
                                                   @Param("eventId") String eventId);

    /**
     * 查询同一 (source_system, event_type, business_ref_no) 已成功处理的最大 sync_version，用于防乱序拦截。
     */
    Long selectMaxProcessedVersion(@Param("sourceSystem") String sourceSystem,
                                   @Param("eventType") String eventType,
                                   @Param("businessRefNo") String businessRefNo);

    /**
     * 仅清理指定 event_id 前缀（如演练台 SIM_）的日志记录，严禁影响真实生产/基准数据。
     */
    int deleteByEventIdPrefix(@Param("prefix") String prefix);
}
