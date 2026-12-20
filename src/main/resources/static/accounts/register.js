// 注册页：提交申请后给出明确结果，成功后引导去登录，不展示后端原始响应。
const form = document.getElementById("register-form");

form.addEventListener("submit", async event => {
  event.preventDefault();
  const payload = {
    loginName: document.getElementById("reg-login").value.trim(),
    displayName: document.getElementById("reg-name").value.trim(),
    password: document.getElementById("reg-pass").value,
    role: document.getElementById("reg-role").value
  };
  if (!payload.loginName || !payload.displayName || !payload.password) {
    notice("register-notice", "请填写登录名、姓名和密码", false);
    return;
  }
  notice("register-notice", "正在提交…");
  const result = await api("/auth/register", { method: "POST", json: payload });
  if (result.body.code === "OK") {
    form.reset();
    notice("register-notice", "申请已提交，请等待管理员审核。审核通过后即可登录。", true);
  } else {
    notice("register-notice", result.status === 0
        ? "网络连接中断，申请结果未确认。请先核实申请状态，再决定是否重新提交。"
        : failMessage(result), false);
  }
});
