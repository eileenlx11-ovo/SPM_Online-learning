// 登录后只返回本站业务页，直接访问登录页则进入个人中心。
function destination() {
  const next = new URLSearchParams(location.search).get("next");
  if (next && /^\/(announcements|accounts|materials|quizzes|attempts|grades|platform|assignments)\/[a-z-]+\.html(?:[?#]|$)/.test(next)
    && !next.startsWith("/accounts/login.html") && !next.startsWith("/accounts/register.html")) {
    return next;
  }
  return "index.html";
}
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
    notice("login-notice", "登录成功，正在进入网站…", true);
    location.replace(destination());
  } else {
    document.getElementById("login-pass").value = "";
    const rejected = result.status === 401 || result.status === 403;
    notice("login-notice", rejected ? "登录失败，请核对账号、密码和审核状态。" : failMessage(result), false);
  }
});

// 已登录时无需再次填写凭据。
loadSession().then(session => {
  if (session?.account) location.replace(destination());
});
