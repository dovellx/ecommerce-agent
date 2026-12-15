package com.moyz.adi.cs.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.moyz.adi.cs.entity.CsMemoryExtractJob;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CsMemoryExtractJobMapper extends BaseMapper<CsMemoryExtractJob> {

    @Insert("""
            INSERT INTO cs_memory_extract_job
                (uuid, source_msg_id, customer_id, bot_id, status, extract_json, actions_json, semantic_applied, error_msg)
            VALUES
                (#{uuid}, #{sourceMsgId}, #{customerId}, #{botId}, 'RECEIVED', '', '', false, '')
            ON CONFLICT (source_msg_id) DO NOTHING
            """)
    int insertIgnore(@Param("uuid") String uuid,
                     @Param("sourceMsgId") long sourceMsgId,
                     @Param("customerId") long customerId,
                     @Param("botId") long botId);

    @Select("""
            SELECT * FROM cs_memory_extract_job
            WHERE source_msg_id = #{sourceMsgId} AND is_deleted = false
            """)
    CsMemoryExtractJob selectBySourceMsgId(@Param("sourceMsgId") long sourceMsgId);

    @Select("""
            SELECT * FROM cs_memory_extract_job
            WHERE source_msg_id = #{sourceMsgId} AND is_deleted = false
            FOR UPDATE
            """)
    CsMemoryExtractJob selectForUpdate(@Param("sourceMsgId") long sourceMsgId);

    @Update("""
            UPDATE cs_memory_extract_job
            SET extract_json = #{extractJson}
            WHERE source_msg_id = #{sourceMsgId}
              AND is_deleted = false
              AND (extract_json IS NULL OR extract_json = '')
            """)
    int saveExtractJsonIfBlank(@Param("sourceMsgId") long sourceMsgId, @Param("extractJson") String extractJson);

    @Update("""
            UPDATE cs_memory_extract_job
            SET actions_json = #{actionsJson}
            WHERE source_msg_id = #{sourceMsgId}
              AND is_deleted = false
              AND (actions_json IS NULL OR actions_json = '')
            """)
    int saveActionsJsonIfBlank(@Param("sourceMsgId") long sourceMsgId, @Param("actionsJson") String actionsJson);
}
