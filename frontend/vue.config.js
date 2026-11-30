const { defineConfig } = require('@vue/cli-service')

// 默认部署在根路径；GitHub Pages 项目站点等子路径部署时通过 PUBLIC_PATH 覆盖
const publicPath = process.env.PUBLIC_PATH || '/'

module.exports = defineConfig({
  publicPath,
  transpileDependencies: true,
  lintOnSave: 'warning',
  productionSourceMap: false,
  devServer: {
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      }
    }
  }
})
