package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.CreditLedgerTxn;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.util.List;

/**
 * 严格只追加不可变账本流水 Mapper（t_credit_ledger_txn）。
 * 禁止提供 UPDATE / DELETE 方法。
 */
@Mapper
public interface CreditLedgerTxnMapper {
    int insert(CreditLedgerTxn txn);

    CreditLedgerTxn selectById(Long txnId);

    CreditLedgerTxn selectByTxnNo(@Param("txnNo") String txnNo);

    CreditLedgerTxn selectBySourceAndIdempotencyKey(@Param("sourceSystem") String sourceSystem,
                                                    @Param("idempotencyKey") String idempotencyKey);

    List<CreditLedgerTxn> selectByQuotaId(@Param("quotaId") Long quotaId);

    List<CreditLedgerTxn> selectByOccupancyId(@Param("occupancyId") Long occupancyId);

    List<CreditLedgerTxn> selectByBusinessRefNoAndType(@Param("businessRefNo") String businessRefNo,
                                                       @Param("txnType") String txnType);
}
