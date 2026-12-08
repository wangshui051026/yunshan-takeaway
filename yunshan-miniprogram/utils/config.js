/**
 * 小程序接口地址配置。
 *
 * - 开发者工具模拟器：用 localhost 即可（后端同机）
 * - 真机预览 / 真机调试：手机与电脑必须同网段，把下面改成电脑的局域网 IP，
 *   例如 'http://192.168.1.12:8080/api'（手机不能访问 localhost）
 * - 真机还需要后端允许跨域来源，并确保 Windows 防火墙放行 8080
 */
export const BASE_URL = 'http://localhost:8080/api'

/** 图片走同一个后端，切换局域网 IP 时和 BASE_URL 一起改 */
export const IMAGE_BASE = 'http://localhost:8080'

/** 待支付超时提示用，与后端 shop_config.order.timeout.minutes 保持一致 */
export const ORDER_TIMEOUT_MINUTES = 15
