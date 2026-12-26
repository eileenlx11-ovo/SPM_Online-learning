// 作业与批改页面的登录区：使用 B 的账号会话（/auth/login、/auth/logout、/auth/session）。
import { loadSession, login, logout, getAccount, explainError } from "/assignments/api.js";

/**
 * 在页面右上角渲染当前登录账号与登录/退出入口。
 * onChange 在登录或退出成功后调用，由页面重新加载自己的数据。
 */
export async function initAuthUI(container, onChange) {
  container.innerHTML = `
    <span id="accountText" class="account-text">正在读取登录状态…</span>
    <div class="account-actions">
      <button type="button" class="btn small" id="loginButton">登录</button>
      <button type="button" class="btn small ghost hidden" id="logoutButton">退出登录</button>
    </div>`;
  const sessionEvents = typeof BroadcastChannel === "function" ? new BroadcastChannel("spm-session") : null;
  const textEl = container.querySelector("#accountText");
  const loginButton = container.querySelector("#loginButton");
  const logoutButton = container.querySelector("#logoutButton");

  const dialog = document.createElement("dialog");
  dialog.id = "loginDialog";
  dialog.setAttribute("aria-labelledby", "loginTitle");
  dialog.innerHTML = `
    <form class="dialog-body" id="loginForm" method="dialog" novalidate>
      <h3 id="loginTitle">登录</h3>
      <p class="dialog-meta">使用已审核的学号或工号登录。</p>
      <label class="field">账号
        <input id="loginName" type="text" autocomplete="username" maxlength="80" required>
      </label>
      <label class="field">密码
        <input id="loginPassword" type="password" autocomplete="current-password" maxlength="128" required>
      </label>
      <span id="loginMessage" class="message" role="status" aria-live="polite"></span>
      <div class="actions" style="margin-top:4px">
        <button type="submit" class="btn primary" id="loginSubmit">登录</button>
        <button type="button" class="btn ghost" id="loginCancel">取消</button>
      </div>
    </form>`;
  document.body.append(dialog);
  const form = dialog.querySelector("#loginForm");
  const nameInput = dialog.querySelector("#loginName");
  const passInput = dialog.querySelector("#loginPassword");
  const messageEl = dialog.querySelector("#loginMessage");
  const submitButton = dialog.querySelector("#loginSubmit");
  const setLoginMessage = (text, type = "") => {
    messageEl.textContent = text || "";
    messageEl.className = `message ${type}`.trim();
  };

  function render() {
    const account = getAccount();
    if (account) {
      textEl.textContent = "";
      loginButton.textContent = "切换账号";
    } else {
      textEl.textContent = "当前未登录（访客）";
      loginButton.textContent = "登录";
    }
    logoutButton.classList.toggle("hidden", !account);
  }

  loginButton.addEventListener("click", () => {
    setLoginMessage("");
    passInput.value = "";
    dialog.showModal();
    nameInput.focus();
  });
  dialog.querySelector("#loginCancel").addEventListener("click", () => dialog.close());
  dialog.addEventListener("close", () => {
    passInput.value = "";
    setLoginMessage("");
  });
  logoutButton.addEventListener("click", async () => {
    logoutButton.disabled = true;
    try {
      await logout();
      sessionEvents?.postMessage("changed");
    } catch (error) {
      // 会话已失效时也按退出处理，保证页面状态与服务器一致
      if (error?.status !== 401) {
        textEl.textContent = explainError(error);
      }
    } finally {
      logoutButton.disabled = false;
    }
    render();
    if (onChange) onChange();
  });
  form.addEventListener("submit", async (event) => {
    event.preventDefault();
    const loginName = nameInput.value.trim();
    const password = passInput.value;
    if (!loginName) return setLoginMessage("请填写账号。", "error");
    if (!password) return setLoginMessage("请填写密码。", "error");
    submitButton.disabled = true;
    setLoginMessage("正在登录…");
    try {
      await login(loginName, password);
      sessionEvents?.postMessage("changed");
      form.reset();
      dialog.close();
      render();
      if (onChange) onChange();
    } catch (error) {
      setLoginMessage(explainError(error), "error");
    } finally {
      submitButton.disabled = false;
    }
  });

  async function refreshIdentity() {
    if (await loadSession()) {
      form.reset();
      render();
      onChange?.();
    }
  }

  await loadSession();
  render();
  window.addEventListener("focus", refreshIdentity);
  window.addEventListener("pageshow", event => { if (event.persisted) refreshIdentity(); });
  sessionEvents?.addEventListener("message", refreshIdentity);
  return { render };
}
