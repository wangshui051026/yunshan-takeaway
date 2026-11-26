<template>
  <div class="login-wrap">
    <div class="login-card">
      <div class="logo">
        <div class="logo-mark">云膳</div>
        <div class="logo-text">
          <h1>云膳外卖 · 商家端</h1>
          <p>接单、派送、完成，一条链路走完</p>
        </div>
      </div>

      <el-form :model="form" :rules="rules" ref="loginForm" label-position="top" @submit.native.prevent>
        <el-form-item label="账号" prop="username">
          <el-input v-model="form.username" placeholder="请输入商家账号" prefix-icon="el-icon-user" />
        </el-form-item>
        <el-form-item label="密码" prop="password">
          <el-input v-model="form.password" type="password" placeholder="请输入密码"
                    prefix-icon="el-icon-lock" show-password @keyup.enter.native="submit" />
        </el-form-item>
        <el-button type="primary" class="submit" :loading="loading" @click="submit">登 录</el-button>
      </el-form>

      <div class="hint">
        <span>演示账号：shop01 / 123456</span>
      </div>
    </div>
  </div>
</template>

<script>
import { login } from '../api/shop'
import { TOKEN_KEY, NAME_KEY } from '../api/request'

export default {
  name: 'LoginView',
  data () {
    return {
      loading: false,
      form: { username: 'shop01', password: '123456' },
      rules: {
        username: [{ required: true, message: '请输入账号', trigger: 'blur' }],
        password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
      }
    }
  },
  methods: {
    submit () {
      this.$refs.loginForm.validate(valid => {
        if (!valid) return
        this.loading = true
        login(this.form.username, this.form.password)
          .then(data => {
            localStorage.setItem(TOKEN_KEY, data.token)
            localStorage.setItem(NAME_KEY, data.name || this.form.username)
            this.$message.success('登录成功，欢迎 ' + (data.name || this.form.username))
            this.$router.replace('/orders')
          })
          .catch(() => {})
          .finally(() => {
            this.loading = false
          })
      })
    }
  }
}
</script>

<style scoped>
.login-wrap {
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #fff5eb 0%, #f5f7fa 55%, #eef4ff 100%);
}

.login-card {
  width: 380px;
  padding: 34px 34px 22px;
  background: #fff;
  border-radius: 12px;
  box-shadow: 0 10px 30px rgba(31, 45, 61, 0.08);
}

.logo {
  display: flex;
  align-items: center;
  margin-bottom: 24px;
}

.logo-mark {
  width: 52px;
  height: 52px;
  border-radius: 12px;
  background: #ff7a45;
  color: #fff;
  font-size: 18px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  margin-right: 14px;
  letter-spacing: 1px;
}

.logo-text h1 {
  font-size: 19px;
  margin: 0 0 4px;
  color: #1f2d3d;
}

.logo-text p {
  margin: 0;
  font-size: 12px;
  color: #909399;
}

.submit {
  width: 100%;
  margin-top: 6px;
  letter-spacing: 3px;
}

.hint {
  margin-top: 16px;
  text-align: center;
  font-size: 12px;
  color: #a8abb2;
}
</style>
