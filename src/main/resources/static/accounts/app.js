import { renderNav } from "/site/navigation.js";
// 个人中心：会话驱动界面，未登录显示引导，登录后展示资料与（管理员专属）账号管理。
// 所有操作结果用文字提示呈现，账号列表渲染成表格，不再输出后端原始 JSON。

let epoch = 0;
let sessionRead = 0;
let photoRead = 0;
let users = [];
let usersVersion = 0;
let account;

function clearAvatar() {
  const avatar = document.getElementById("avatar-view");
  if (avatar.src) URL.revokeObjectURL(avatar.src);
  avatar.removeAttribute("src");
  avatar.hidden = true;
}

function clearPrivateView() {
  epoch++;
  account = null;
  users = [];
  ++usersVersion;
  notice("admin-notice","");
  renderNav("accounts",null);
  sessionRead++;
  photoRead++;
  csrf = "";
  document.getElementById("member").hidden = true;
  document.getElementById("administration").hidden = true;
  document.getElementById("user-list").replaceChildren();
  for (const id of ["user-search", "profile-name", "pwd-old", "pwd-new", "avatar-file"]) {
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
  account = user;
  selectPanel();
}

function selectPanel() {
  const admin = account?.role === "ADMIN" && location.hash === "#administration";
  document.getElementById("administration").hidden = !admin;
  document.getElementById("my-account").hidden = admin;
  document.title = (admin ? "账号管理" : "个人中心") + " · SPM 在线学习";
  renderNav(admin ? "accounts" : "personal",account);
  notice("admin-notice","");
  notice("page-notice","");
  if (admin) reloadUserList().catch(showError);
}
window.addEventListener("hashchange",selectPanel);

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
  if (!user) renderNav("personal",null);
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

const management = {
  PENDING: [["approve","通过审核"], ["reject","驳回"]],
  ACTIVE: [["disable","禁用"], ["reset","重置密码"]],
  DISABLED: [["enable","启用"], ["reset","重置密码"]]
};

function renderUsers() {
  const box = document.getElementById("user-list");
  const query = document.getElementById("user-search").value.trim().toLowerCase();
  const items = users.filter(u => [u.loginName,u.displayName,u.id].some(v => String(v).toLowerCase().includes(query)));
  if (!items.length) {
    box.innerHTML = '<p class="intro">没有符合条件的账号。</p>';
    return;
  }
  const rows = items.map(u => {
    const buttons = u.role === "ADMIN" ? [] : management[u.status] || [];
    const controls = buttons.map(([action,label]) =>
      `<button class="mini" data-action="${action}" data-id="${u.id}">${label}</button>`).join("");
    return `<tr><td>${u.id}</td><td>${escapeHtml(u.loginName)}</td><td>${escapeHtml(u.displayName)}</td>`
        + `<td>${ROLE_LABEL[u.role]}</td><td>${STATUS_LABEL[u.status]}</td><td>${controls}</td></tr>`;
  }).join("");
  box.innerHTML = '<table class="users"><thead><tr><th>编号</th><th>登录名</th><th>姓名</th>'
      + '<th>角色</th><th>状态</th><th>操作</th></tr></thead><tbody>' + rows + '</tbody></table>';
}
document.getElementById("user-search").addEventListener("input",renderUsers);

async function reloadUserList() {
  const read = ++usersVersion;
  const result = await request("/admin/users");
  if (read !== usersVersion) return;
  if (result.body.code !== "OK") return notice("admin-notice", failMessage(result), false);
  users = result.body.data.items.sort((a,b) => Number(b.status === "PENDING") - Number(a.status === "PENDING"));
  renderUsers();
}

async function manage(name, id) {
  const target = users.find(user => user.id === id);
  if (!target) return;
  const who = target.displayName + "（" + target.loginName + "）";
  const prompts = {
    reset:"要为" + who + "重置密码吗？旧密码和已登录的会话将立即失效。",
    disable:"确认禁用" + who + "吗？该用户将立即退出登录。",
    reject:"确认驳回" + who + "的注册申请吗？"
  };
  if (prompts[name] && !window.confirm(prompts[name])) return;
  const actions = {
    approve:["/admin/users/"+id+"/review","POST",{approved:true},"已通过审核"],
    reject:["/admin/users/"+id+"/review","POST",{approved:false},"已驳回申请"],
    enable:["/users/"+id+"/status","PATCH",{status:"ACTIVE"},"已启用"],
    disable:["/users/"+id+"/status","PATCH",{status:"DISABLED"},"已禁用"],
    reset:["/admin/users/"+id+"/reset-password","POST",undefined,"已重置密码"]
  };
  const [path,method,json,label] = actions[name];
  const result = await request(path, {method,json});
  const ok = result.body.code === "OK";
  const message = ok && name === "reset" ? who + " 的临时密码为 " + result.body.data.password :
      ok ? who + " " + label : failMessage(result);
  notice("admin-notice", message, ok);
  document.getElementById("admin-notice").scrollIntoView({block:"nearest"});
  await reloadUserList();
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
    case "list-users":
      notice("admin-notice","");
      return reloadUserList();
  }
}

function showError(error) {
  if (error.name !== "AbortError") {
    notice(document.getElementById("administration").hidden ? "page-notice" : "admin-notice",
      "操作未完成，请刷新并核实结果。",false);
  }
}

document.addEventListener("click", event => {
  const button = event.target.closest("button[data-action]");
  if (!button) return;
  button.disabled = true;
  const name = button.dataset.action;
  const result = button.dataset.id ? manage(name,Number(button.dataset.id)) : action(name);
  result.catch(showError).finally(() => {button.disabled = false;});
});

renderSession();
