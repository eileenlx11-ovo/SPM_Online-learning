// 登录页：成功后携带会话跳转个人中心；失败原地提示，不暴露后端原始响应。
const form = document.getElementById("login-form");

form.addEventListener("submit", async event => {
  event.preventDefault();
  notice("login-notice", "正在登录…");
  const result = await api("/auth/login", {
    method: "POST",
    json: {
      loginName: document.getElementById("login-name").value.trim(),
      password: document.getElementById("login-pass").value
    }
  });
  if (result.body.code === "OK") {
    notifySessionChange();
    document.getElementById("login-pass").value = "";
    notice("login-notice", "登录成功，正在进入个人中心…", true);
    location.href = "index.html";
  } else {
    document.getElementById("login-pass").value = "";
    const rejected = result.status === 401 || result.status === 403;
    notice("login-notice", rejected ? "登录失败，请核对账号、密码和审核状态。" : failMessage(result), false);
  }
});

// 已登录时直接回个人中心，避免重复登录。
loadSession().then(session => {
  if (session?.account) location.href = "index.html";
});
