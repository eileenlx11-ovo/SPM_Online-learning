// 个人中心：会话驱动界面，未登录显示引导，登录后展示资料与（管理员专属）账号管理。
// 所有操作结果用文字提示呈现，账号列表渲染成表格，不再输出后端原始 JSON。

let epoch = 0;
let sessionRead = 0;
let photoRead = 0;

function clearAvatar() {
  const avatar = document.getElementById("avatar-view");
  if (avatar.src) URL.revokeObjectURL(avatar.src);
  avatar.removeAttribute("src");
  avatar.hidden = true;
}

function clearPrivateView() {
  epoch++;
  sessionRead++;
  photoRead++;
  csrf = "";
  document.getElementById("member").hidden = true;
  document.getElementById("administration").hidden = true;
  document.getElementById("user-list").replaceChildren();
  for (const id of ["target-id", "profile-name", "pwd-old", "pwd-new", "avatar-file"]) {
    document.getElementById(id).value = "";
  }
  for (const id of ["display-name", "identity-meta"]) document.getElementById(id).textContent = "";
  notice("page-notice", "");
  clearAvatar();
}

async function loadAvatar() {
  const read = ++photoRead;
  try {
    const response = await fetch("/api/v1/me/avatar", { credentials: "same-origin", cache: "no-store" });
    if (!response.ok) return;
    const blob = await response.blob();
    if (read !== photoRead) return;
    const avatar = document.getElementById("avatar-view");
    avatar.src = URL.createObjectURL(blob);
    avatar.hidden = false;
  } catch {
    // 图片读取失败时仍可使用资料表单。
  }
}

function showIdentity(user) {
  document.getElementById("display-name").textContent = user.displayName || user.loginName;
  const meta = [ROLE_LABEL[user.role] || user.role, STATUS_LABEL[user.status] || user.status, user.loginName]
      .filter(Boolean).join(" · ");
  document.getElementById("identity-meta").textContent = meta;
  document.getElementById("profile-name").value = user.displayName || "";
  photoRead++;
  clearAvatar();
  if (user.avatarFileId) loadAvatar();
  document.getElementById("administration").hidden = user.role !== "ADMIN";
}

async function renderSession(refresh = false) {
  const read = ++sessionRead;
  const session = await loadSession();
  if (read !== sessionRead) return false;
  const user = session?.account;
  const changed = csrf !== (session?.csrfToken || "");
  if (changed) clearPrivateView();
  document.getElementById("guest").hidden = !!user;
  document.getElementById("member").hidden = !user;
  csrf = session?.csrfToken || "";
  if (user && (changed || refresh)) showIdentity(user);
  return true;
}

function sessionChanged() {
  clearPrivateView();
  if (!document.hidden) renderSession();
}

sessionEvents?.addEventListener("message", sessionChanged);
window.addEventListener("pagehide", clearPrivateView);
window.addEventListener("pageshow", event => { if (event.persisted) sessionChanged(); });
window.addEventListener("focus", () => { if (!document.hidden) renderSession(); });
document.addEventListener("visibilitychange", () => {
  if (document.hidden) clearPrivateView();
  else renderSession();
});

async function request(path, options) {
  const started = epoch;
  const result = await api(path, options);
  if (started !== epoch) throw new DOMException("会话已变更", "AbortError");
  if (result.status === 401 || result.status === 403) {
    sessionChanged();
    throw new DOMException("请重新确认登录状态", "AbortError");
  }
  return result;
}

function escapeHtml(value) {
  return String(value ?? "").replace(/[&<>"']/g, ch => (
    { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[ch]
  ));
}

function renderUsers(items) {
  const box = document.getElementById("user-list");
  if (!Array.isArray(items) || !items.length) {
    box.innerHTML = '<p class="intro">暂无账号。</p>';
    return;
  }
  const rows = items.map(u => {
    const id = Number(u.id) || 0;
    return `<tr><td>${id}</td><td>${escapeHtml(u.loginName)}</td><td>${escapeHtml(u.displayName)}</td>`
        + `<td>${ROLE_LABEL[u.role] || u.role}</td><td>${STATUS_LABEL[u.status] || u.status}</td>`
        + `<td><button class="mini" data-action="pick" data-id="${id}">选择</button></td></tr>`;
  }).join("");
  box.innerHTML = '<table class="users"><thead><tr><th>编号</th><th>登录名</th><th>姓名</th>'
      + '<th>角色</th><th>状态</th><th></th></tr></thead><tbody>' + rows + '</tbody></table>';
}

async function reloadUserList() {
  const result = await request("/admin/users");
  if (result.body.code === "OK") renderUsers(result.body.data.items);
}

function targetId() {
  const id = document.getElementById("target-id").value.trim();
  if (!id) {
    notice("page-notice", "请先填写账号编号", false);
    return null;
  }
  return id;
}

async function finish(message, ok) {
  if (!ok || await renderSession(true)) notice("page-notice", message, ok);
}

async function action(name) {
  switch (name) {
    case "logout": {
      const result = await request("/auth/logout", { method: "POST" });
      if (result.body.code !== "OK") return notice("page-notice", failMessage(result), false);
      notifySessionChange();
      sessionChanged();
      return;
    }
    case "profile": {
      const result = await request("/me/profile", {
        method: "PATCH", json: { displayName: document.getElementById("profile-name").value.trim() }
      });
      return finish(result.body.code === "OK" ? "资料已更新" : failMessage(result), result.body.code === "OK");
    }
    case "password": {
      const oldPassword = document.getElementById("pwd-old").value;
      const newPassword = document.getElementById("pwd-new").value;
      if (!oldPassword || !newPassword) return notice("page-notice", "请填写原密码和新密码", false);
      const result = await request("/me/password", { method: "PATCH", json: { oldPassword, newPassword } });
      document.getElementById("pwd-old").value = document.getElementById("pwd-new").value = "";
      if (result.body.code !== "OK") return notice("page-notice", failMessage(result), false);
      notifySessionChange();
      clearPrivateView();
      document.getElementById("guest").hidden = false;
      notice("page-notice", "密码已更新，请使用新密码重新登录。", true);
      return;
    }
    case "avatar": {
      const file = document.getElementById("avatar-file").files[0];
      if (!file) return notice("page-notice", "请先选择一张图片", false);
      const form = new FormData();
      form.append("file", file);
      const result = await request("/me/avatar", { method: "POST", body: form });
      return finish(result.body.code === "OK" ? "头像已更新" : failMessage(result), result.body.code === "OK");
    }
    case "list-users": {
      const result = await request("/admin/users");
      if (result.body.code === "OK") {
        renderUsers(result.body.data.items);
        notice("page-notice", "已加载账号列表", true);
      } else {
        notice("page-notice", failMessage(result), false);
      }
      return;
    }
    case "approve":
    case "reject": {
      const id = targetId();
      if (!id) return;
      const result = await request(`/admin/users/${id}/review`, {
        method: "POST", json: { approved: name === "approve" }
      });
      notice("page-notice", result.body.code === "OK"
          ? (name === "approve" ? "已通过审核" : "已驳回申请") : failMessage(result), result.body.code === "OK");
      await reloadUserList();
      return;
    }
    case "disable":
    case "enable": {
      const id = targetId();
      if (!id) return;
      const result = await request(`/users/${id}/status`, {
        method: "PATCH", json: { status: name === "disable" ? "DISABLED" : "ACTIVE" }
      });
      notice("page-notice", result.body.code === "OK"
          ? (name === "disable" ? "账号已禁用" : "账号已启用") : failMessage(result), result.body.code === "OK");
      await reloadUserList();
      return;
    }
    case "reset": {
      const id = targetId();
      if (!id) return;
      const result = await request(`/admin/users/${id}/reset-password`, { method: "POST" });
      if (result.body.code === "OK") {
        notice("page-notice", "密码已重置为：" + result.body.data.password, true);
      } else {
        notice("page-notice", failMessage(result), false);
      }
      return;
    }
  }
}

document.addEventListener("click", event => {
  const button = event.target.closest("button[data-action]");
  if (!button) return;
  const name = button.dataset.action;
  if (name === "pick") {
    document.getElementById("target-id").value = button.dataset.id;
    return;
  }
  action(name).catch(error => {
    if (error.name !== "AbortError") notice("page-notice", "操作未完成，请刷新并核实结果。", false);
  });
});

renderSession();
