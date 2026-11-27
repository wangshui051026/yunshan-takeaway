package com.yunshan.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.user.dto.AddressDTO;
import com.yunshan.user.entity.AddressBook;
import com.yunshan.user.mapper.AddressBookMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 收货地址（user 模块独占）。
 *
 * <p>不变量：每个用户**最多一个**默认地址。所有写操作结束时都调 {@link #ensureDefault} 兜底，
 * 避免出现"一个默认都没有"（结算页取不到地址）或"两个都是默认"（列表排序乱掉）。
 */
@Service
public class AddressService {

    /** 单用户地址上限：挡住批量刷接口，也别让列表长到滑不到底 */
    private static final int MAX_ADDRESS = 20;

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

    @Transactional
    public AddressBook create(Long userId, AddressDTO dto) {
        Long count = addressBookMapper.selectCount(
                new LambdaQueryWrapper<AddressBook>().eq(AddressBook::getUserId, userId));
        long total = count == null ? 0L : count;
        if (total >= MAX_ADDRESS) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "最多保存 " + MAX_ADDRESS + " 个地址");
        }

        AddressBook address = new AddressBook();
        address.setUserId(userId);
        apply(dto, address);
        // 第一条地址无论用户传什么，直接设为默认，否则结算页无地址可用
        address.setIsDefault(total == 0 || isTrue(dto.getIsDefault()) ? 1 : 0);
        addressBookMapper.insert(address);

        if (address.getIsDefault() == 1) {
            clearDefaultExcept(userId, address.getId());
        }
        ensureDefault(userId);
        return addressBookMapper.selectById(address.getId());
    }

    @Transactional
    public AddressBook update(Long userId, Long addressId, AddressDTO dto) {
        AddressBook address = requireOwned(userId, addressId);
        apply(dto, address);
        if (isTrue(dto.getIsDefault())) {
            address.setIsDefault(1);
        }
        addressBookMapper.updateById(address);

        if (address.getIsDefault() != null && address.getIsDefault() == 1) {
            clearDefaultExcept(userId, addressId);
        }
        ensureDefault(userId);
        return addressBookMapper.selectById(addressId);
    }

    @Transactional
    public void delete(Long userId, Long addressId) {
        AddressBook address = requireOwned(userId, addressId);
        addressBookMapper.deleteById(addressId);
        if (address.getIsDefault() != null && address.getIsDefault() == 1) {
            // 删掉的是默认地址，把剩下最新的一条顶上来
            ensureDefault(userId);
        }
    }

    @Transactional
    public AddressBook setDefault(Long userId, Long addressId) {
        AddressBook address = requireOwned(userId, addressId);
        addressBookMapper.update(null, new LambdaUpdateWrapper<AddressBook>()
                .eq(AddressBook::getUserId, userId)
                .set(AddressBook::getIsDefault, 0));
        addressBookMapper.update(null, new LambdaUpdateWrapper<AddressBook>()
                .eq(AddressBook::getId, address.getId())
                .set(AddressBook::getIsDefault, 1));
        return addressBookMapper.selectById(addressId);
    }

    /** 下单用的地址：指定 id 就校验归属，不指定就取默认地址。 */
    public AddressBook requireUsable(Long userId, Long addressBookId) {
        if (addressBookId == null) {
            List<AddressBook> list = list(userId);
            if (list.isEmpty()) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "还没有收货地址，请先添加");
            }
            return list.get(0);
        }
        return requireOwned(userId, addressBookId);
    }

    private AddressBook requireOwned(Long userId, Long addressId) {
        AddressBook address = addressBookMapper.selectById(addressId);
        if (address == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "收货地址不存在");
        }
        if (!address.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权操作他人的收货地址");
        }
        return address;
    }

    /** 保证有且只有一个默认地址；没有默认时把最新一条顶上去。 */
    private void ensureDefault(Long userId) {
        Long defaults = addressBookMapper.selectCount(
                new LambdaQueryWrapper<AddressBook>()
                        .eq(AddressBook::getUserId, userId)
                        .eq(AddressBook::getIsDefault, 1));
        if (defaults == null || defaults == 0) {
            List<AddressBook> list = list(userId);
            if (!list.isEmpty()) {
                addressBookMapper.update(null, new LambdaUpdateWrapper<AddressBook>()
                        .eq(AddressBook::getId, list.get(0).getId())
                        .set(AddressBook::getIsDefault, 1));
            }
        }
    }

    private void clearDefaultExcept(Long userId, Long addressId) {
        addressBookMapper.update(null, new LambdaUpdateWrapper<AddressBook>()
                .eq(AddressBook::getUserId, userId)
                .ne(AddressBook::getId, addressId)
                .set(AddressBook::getIsDefault, 0));
    }

    private void apply(AddressDTO dto, AddressBook address) {
        address.setConsignee(trim(dto.getConsignee()));
        address.setPhone(trim(dto.getPhone()));
        address.setProvince(trim(dto.getProvince()));
        address.setCity(trim(dto.getCity()));
        address.setDistrict(trim(dto.getDistrict()));
        address.setDetail(trim(dto.getDetail()));
        address.setLabel(trim(dto.getLabel()));
    }

    private boolean isTrue(Integer flag) {
        return flag != null && flag == 1;
    }

    private String trim(String value) {
        return value == null ? null : value.trim();
    }
}
