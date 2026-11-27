module.exports = {
  publicPath: '/',
  outputDir: 'dist',
  productionSourceMap: false,
  devServer: {
    port: 8082,
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:8080',
        changeOrigin: true
      },
      // 菜品图由后端静态目录提供，dev 下不转发的话缩略图全是裂图（alt 文本会显示成菜名）
      '/images': {
        target: 'http://127.0.0.1:8080',
        changeOrigin: true
      }
    }
  }
}
