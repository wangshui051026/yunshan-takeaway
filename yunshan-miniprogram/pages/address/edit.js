import { getAddressList, createAddress, updateAddress } from '../../utils/api'
import { hasToken } from '../../utils/request'

const EMPTY_FORM = {
  consignee: '',
  phone: '',
  province: '',
  city: '',
  district: '',
  detail: '',
  label: '',
  isDefault: false
}

Page({
  data: {
    id: null,
    form: Object.assign({}, EMPTY_FORM),
    region: [],
    regionText: '',
    tagOptions: ['家', '公司', '学校'],
    saving: false
  },

  onLoad (options) {
    if (!hasToken()) {
      wx.reLaunch({ url: '/pages/login/login' })
      return
    }
    if (options && options.id) {
      this.setData({ id: Number(options.id) })
      wx.setNavigationBarTitle({ title: '编辑地址' })
      this.loadExisting()
    } else {
      wx.setNavigationBarTitle({ title: '新增地址' })
      // 没有地址时默认勾上"设为默认"，省一步
      this.setData({ 'form.isDefault': true })
    }
  },

  loadExisting () {
    getAddressList()
      .then(list => {
        const target = (list || []).filter(item => item.id === this.data.id)[0]
        if (!target) return
        const region = [target.province || '', target.city || '', target.district || '']
        this.setData({
          form: {
            consignee: target.consignee || '',
            phone: target.phone || '',
            province: region[0],
            city: region[1],
            district: region[2],
            detail: target.detail || '',
            label: target.label || '',
            isDefault: target.isDefault === 1
          },
          region,
          regionText: region.join(' ')
        })
      })
      .catch(() => {})
  },

  onInput (e) {
    const key = e.currentTarget.dataset.key
    const patch = {}
    patch['form.' + key] = e.detail.value
    this.setData(patch)
  },

  onRegion (e) {
    const region = e.detail.value || []
    this.setData({
      region,
      regionText: region.join(' '),
      'form.province': region[0] || '',
      'form.city': region[1] || '',
      'form.district': region[2] || ''
    })
  },

  onTag (e) {
    const tag = e.currentTarget.dataset.tag
    // 再点一次取消
    this.setData({ 'form.label': this.data.form.label === tag ? '' : tag })
  },

  onDefault (e) {
    this.setData({ 'form.isDefault': e.detail.value })
  },

  validate () {
    const form = this.data.form
    if (!form.consignee || !form.consignee.trim()) {
      wx.showToast({ title: '请填写联系人', icon: 'none' })
      return false
    }
    if (!/^1[3-9]\d{9}$/.test(form.phone)) {
      wx.showToast({ title: '手机号格式不对', icon: 'none' })
      return false
    }
    if (!form.detail || !form.detail.trim()) {
      wx.showToast({ title: '请填写详细地址', icon: 'none' })
      return false
    }
    return true
  },

  onSave () {
    if (this.data.saving || !this.validate()) return
    const form = this.data.form
    const payload = {
      consignee: form.consignee.trim(),
      phone: form.phone.trim(),
      province: form.province,
      city: form.city,
      district: form.district,
      detail: form.detail.trim(),
      label: form.label,
      isDefault: form.isDefault ? 1 : 0
    }

    this.setData({ saving: true })
    const task = this.data.id ? updateAddress(this.data.id, payload) : createAddress(payload)
    task
      .then(() => {
        this.setData({ saving: false })
        wx.showToast({ title: '已保存', icon: 'success' })
        setTimeout(() => wx.navigateBack(), 500)
      })
      .catch(() => {
        this.setData({ saving: false })
      })
  }
})
