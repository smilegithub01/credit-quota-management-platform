package com.bank.creditquota.dto;

import com.bank.creditquota.entity.CreditQuota;
import lombok.Getter;

import java.util.List;
import java.util.Map;

/** 全账本口径及本页小计均来自本次分页读取的同一快照。 */
@Getter
public class QuotaPage extends PageResult<CreditQuota> {
    private final Map<String, Object> summary;
    private final Map<String, Object> pageSummary;

    private final Map<String, Object> otherPagesSummary;
    private final Map<String, Object> outsideFilterSummary;

    public QuotaPage(List<CreditQuota> rows, long total, int page, int size,
                     Map<String, Object> summary, Map<String, Object> pageSummary,
                     Map<String, Object> otherPagesSummary, Map<String, Object> outsideFilterSummary) {
        super(rows, total, page, size);
        this.summary = summary;
        this.pageSummary = pageSummary;
        this.otherPagesSummary = otherPagesSummary;
        this.outsideFilterSummary = outsideFilterSummary;
    }

    public Object getFilterBasis() {
        return summary.get("filterBasis");
    }
}
