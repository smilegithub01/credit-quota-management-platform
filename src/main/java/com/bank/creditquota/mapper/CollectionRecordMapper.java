package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.CollectionRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface CollectionRecordMapper {
    int insert(CollectionRecord record);

    CollectionRecord selectById(Long collectionId);

    List<CollectionRecord> selectByOverdueId(@Param("overdueId") Long overdueId);
}
