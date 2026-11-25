package com.yunshan.payment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.payment.entity.PaymentRecord;
import com.yunshan.payment.mapper.PaymentRecordMapper;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 支付流水读写。order_id 唯一索引是"一单只付一次"的最后一道防线。
 */
@Service
public class PaymentRecordService {

    private final PaymentRecordMapper paymentRecordMapper;

    public PaymentRecordService(PaymentRecordMapper paymentRecordMapper) {
        this.paymentRecordMapper = paymentRecordMapper;
    }

    public PaymentRecord findByOrderId(Long orderId) {
        List<PaymentRecord> list = paymentRecordMapper.selectList(
                new LambdaQueryWrapper<PaymentRecord>().eq(PaymentRecord::getOrderId, orderId));
        return list.isEmpty() ? null : list.get(0);
    }

    public void save(PaymentRecord record) {
        paymentRecordMapper.insert(record);
    }
}
