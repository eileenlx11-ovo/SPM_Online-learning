// 个人中心：会话驱动界面，未登录显示引导，登录后展示资料与（管理员专属）账号管理。
// 所有操作结果用文字提示呈现，账号列表渲染成表格，不再输出后端原始 JSON。

function showIdentity(user) {
  document.getElementById("display-name").textContent = user.displayName || user.loginName;
  const meta = [ROLE_LABEL[user.role] || user.role, STATUS_LABEL[user.status] || user.status, user.loginName]
      .filter(Boolean).join(" · ");
  document.getElementById("identity-meta").textContent = meta;
  document.getElementById("profile-name").value = user.displayName || "";
  const avatar = document.getElementById("avatar-view");
  if (user.avatarFileId) {
    fetch("/api/v1/me/avatar", { credentials: "same-origin" }).then(async response => {
      if (response.ok) {
        avatar.src = URL.createObjectURL(await response.blob());
        avatar.hidden = false;
      } else {
        avatar.hidden = true;
      }
    });
  } else {
    avatar.hidden = true;
  }
  document.getElementById("administration").hidden = user.role !== "ADMIN";
}

async function renderSession() {
  const user = await loadSession();
  document.getElementById("guest").hidden = !!user;
  document.getElementById("member").hidden = !user;
  if (user) showIdentity(user);
  else notice("page-notice", "");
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
  const result = await api("/admin/users");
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

function finish(message, ok) {
  notice("page-notice", message, ok);
  return renderSession();
}

async function action(name) {
  switch (name) {
    case "logout":
      await api("/auth/logout", { method: "POST" });
      csrf = "";
      location.reload();
      return;
    case "profile": {
      const result = await api("/me/profile", {
        method: "PATCH", json: { displayName: document.getElementById("profile-name").value.trim() }
      });
      return finish(result.body.code === "OK" ? "资料已更新" : failMessage(result), result.body.code === "OK");
    }
    case "password": {
      const oldPassword = document.getElementById("pwd-old").value;
      const newPassword = document.getElementById("pwd-new").value;
      if (!oldPassword || !newPassword) return notice("page-notice", "请填写原密码和新密码", false);
      const result = await api("/me/password", { method: "PATCH", json: { oldPassword, newPassword } });
      document.getElementById("pwd-old").value = document.getElementById("pwd-new").value = "";
      return finish(result.body.code === "OK" ? "密码已更新" : failMessage(result), result.body.code === "OK");
    }
    case "avatar": {
      const file = document.getElementById("avatar-file").files[0];
      if (!file) return notice("page-notice", "请先选择一张图片", false);
      const form = new FormData();
      form.append("file", file);
      const result = await api("/me/avatar", { method: "POST", body: form });
      return finish(result.body.code === "OK" ? "头像已更新" : failMessage(result), result.body.code === "OK");
    }
    case "list-users": {
      const result = await api("/admin/users");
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
      const result = await api(`/admin/users/${id}/review`, {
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
      const result = await api(`/users/${id}/status`, {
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
      const result = await api(`/admin/users/${id}/reset-password`, { method: "POST" });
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
  Promise.resolve(action(name)).catch(error => notice("page-notice", String(error), false));
});

renderSession();
