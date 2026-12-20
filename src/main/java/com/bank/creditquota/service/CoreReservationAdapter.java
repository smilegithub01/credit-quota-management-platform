package com.bank.creditquota.service;

import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.dto.CoreReservationProtocolRequest;
import com.bank.creditquota.dto.ReservationFsmRequest;
import com.bank.creditquota.dto.ReservationRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 核心预占/确认标准协议适配器（阶段 C-2）。
 * 对接 {@link ReservationFsmService} 提供预占、全额确认、部分确认、取消、晚到强入账协议，
 * 并由 {@link DirectOccupyGuard} 拦截非法的直接占用请求。
 */
@Service
public class CoreReservationAdapter {

    private final ReservationFsmService reservationFsmService;
    private final DirectOccupyGuard directOccupyGuard;

    @Autowired
    public CoreReservationAdapter(ReservationFsmService reservationFsmService,
                                  DirectOccupyGuard directOccupyGuard) {
        this.reservationFsmService = reservationFsmService;
        this.directOccupyGuard = directOccupyGuard;
    }

    public ReservationRecord reserve(CoreReservationProtocolRequest request) {
        return reservationFsmService.reserve(toFsmRequest(request), LocalDate.now());
    }

    public ReservationRecord confirm(CoreReservationProtocolRequest request) {
        return reservationFsmService.confirm(toFsmRequest(request), LocalDateTime.now());
    }

    public ReservationRecord partialConfirm(CoreReservationProtocolRequest request) {
        if (request == null || request.getNominalAmt() == null) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": 部分确认必须指定 nominalAmt");
        }
        return reservationFsmService.confirm(toFsmRequest(request), LocalDateTime.now());
    }

    public ReservationRecord cancel(CoreReservationProtocolRequest request) {
        if (request == null || request.getReservationNo() == null || request.getReservationNo().isBlank()) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": 取消预占必须指定 reservationNo");
        }
        return reservationFsmService.cancel(request.getReservationNo(), request.getOperator(), request.getReason());
    }

    public ReservationRecord lateConfirm(CoreReservationProtocolRequest request) {
        ReservationFsmRequest fsmReq = toFsmRequest(request);
        return reservationFsmService.confirm(fsmReq, LocalDateTime.now());
    }

    public boolean checkDirectOccupyAllowed(boolean isSimChannel) {
        return directOccupyGuard.isAllowed(isSimChannel);
    }

    public void assertDirectOccupyAllowed(boolean isSimChannel) {
        directOccupyGuard.assertAllowed(isSimChannel);
    }

    public ReservationRecord getReservation(String reservationNo) {
        return reservationFsmService.getByReservationNo(reservationNo);
    }

    private ReservationFsmRequest toFsmRequest(CoreReservationProtocolRequest src) {
        if (src == null) {
            return null;
        }
        ReservationFsmRequest dst = new ReservationFsmRequest();
        dst.setRequestId(src.getRequestId());
        dst.setCoreTxnNo(src.getCoreTxnNo());
        dst.setReservationNo(src.getReservationNo());
        dst.setQuotaId(src.getQuotaId());
        dst.setApprovalId(src.getApprovalId());
        dst.setCustomerId(src.getCustomerId());
        dst.setBusinessSystem(src.getBusinessSystem() != null ? src.getBusinessSystem() : "CORE_BANK");
        dst.setBusinessRefNo(src.getBusinessRefNo());
        dst.setProductCode(src.getProductCode());
        dst.setNominalAmt(src.getNominalAmt());
        dst.setExposureAmt(src.getExposureAmt());
        dst.setExpireAt(src.getExpireAt());
        dst.setOperator(src.getOperator());
        dst.setReason(src.getReason());
        return dst;
    }
}
