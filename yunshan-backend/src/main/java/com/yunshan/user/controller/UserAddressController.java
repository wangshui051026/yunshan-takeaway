package com.yunshan.user.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import com.yunshan.user.dto.AddressDTO;
import com.yunshan.user.entity.AddressBook;
import com.yunshan.user.service.AddressService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 收货地址（U-05）：查询 + 增删改 + 设默认。
 */
@RestController
@RequestMapping("/api/user/address")
public class UserAddressController {

    private final AddressService addressService;

    public UserAddressController(AddressService addressService) {
        this.addressService = addressService;
    }

    @GetMapping("/list")
    public Result<List<AddressBook>> list(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId) {
        return Result.ok(addressService.list(userId));
    }

    @PostMapping
    public Result<AddressBook> create(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                      @Valid @RequestBody AddressDTO dto) {
        return Result.ok(addressService.create(userId, dto));
    }

    @PutMapping("/{id}")
    public Result<AddressBook> update(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                      @PathVariable Long id,
                                      @Valid @RequestBody AddressDTO dto) {
        return Result.ok(addressService.update(userId, id, dto));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                               @PathVariable Long id) {
        addressService.delete(userId, id);
        return Result.ok(null);
    }

    @PostMapping("/{id}/default")
    public Result<AddressBook> setDefault(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                          @PathVariable Long id) {
        return Result.ok(addressService.setDefault(userId, id));
    }

    /** 结算页用：直接给出「要用的那个地址」和完整地址串，省得前端自己拼。 */
    @GetMapping("/default")
    public Result<Map<String, Object>> defaultAddress(
            @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId) {
        AddressBook address = addressService.requireUsable(userId, null);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", address.getId());
        data.put("consignee", address.getConsignee());
        data.put("phone", address.getPhone());
        data.put("fullAddress", address.fullAddress());
        data.put("label", address.getLabel());
        return Result.ok(data);
    }
}
