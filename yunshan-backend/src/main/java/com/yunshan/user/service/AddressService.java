package com.yunshan.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.user.entity.AddressBook;
import com.yunshan.user.mapper.AddressBookMapper;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 收货地址（user 模块独占）。
 */
@Service
public class AddressService {

    private final AddressBookMapper addressBookMapper;

    public AddressService(AddressBookMapper addressBookMapper) {
        this.addressBookMapper = addressBookMapper;
    }

    /** 我的地址：默认地址排最前，其余按 id 倒序。 */
    public List<AddressBook> list(Long userId) {
        return addressBookMapper.selectList(
                new LambdaQueryWrapper<AddressBook>()
                        .eq(AddressBook::getUserId, userId)
                        .orderByDesc(AddressBook::getIsDefault)
                        .orderByDesc(AddressBook::getId));
    }

    /** 下单用的地址：指定 id 就校验归属，不指定就取默认地址。 */
    public AddressBook requireUsable(Long userId, Long addressBookId) {
        AddressBook address;
        if (addressBookId == null) {
            List<AddressBook> list = list(userId);
            if (list.isEmpty()) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "还没有收货地址，请先添加");
            }
            address = list.get(0);
        } else {
            address = addressBookMapper.selectById(addressBookId);
            if (address == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "收货地址不存在");
            }
        }
        if (!address.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权使用他人的收货地址");
        }
        return address;
    }
}
