module.exports = {
  publicPath: '/',
  outputDir: 'dist',
  productionSourceMap: false,
  devServer: {
    port: 8081,
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:8080',
        changeOrigin: true
      },
      // 菜品图片由后端静态目录提供，dev 下必须转发，否则 <img> 404（显示成裂图）
      '/images': {
        target: 'http://127.0.0.1:8080',
        changeOrigin: true
      },
      // 来单长连接：必须显式开 ws，否则 dev server 会把升级请求当普通 HTTP 处理
      '/ws': {
        target: 'http://127.0.0.1:8080',
        changeOrigin: true,
        ws: true
      }
    }
  }
}
