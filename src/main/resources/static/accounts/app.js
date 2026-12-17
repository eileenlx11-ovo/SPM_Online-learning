const $ = id => document.getElementById(id);
let csrf = "";

function show(id, value) {
  $(id).textContent = typeof value === "string" ? value : JSON.stringify(value, null, 2);
}

async function call(path, options = {}) {
  const headers = { ...(options.headers || {}) };
  if (csrf) headers["X-CSRF-Token"] = csrf;
  if (options.json !== undefined) {
    headers["Content-Type"] = "application/json";
    options.body = JSON.stringify(options.json);
  }
  const response = await fetch("/api/v1" + path, { ...options, headers, credentials: "same-origin" });
  const body = await response.json();
  return { status: response.status, body };
}

function report(id, result) {
  show(id, { status: result.status, ...result.body });
  return result;
}

async function refreshMe() {
  const result = await call("/auth/session");
  const account = result.body.data?.account;
  csrf = result.body.data?.csrfToken || "";
  $("administration").hidden = account?.role !== "ADMIN";
  if ($("administration").hidden) show("admin-out", "");
  show("me-view", account || "请先登录");
  if (account?.avatarFileId) {
    const image = await fetch("/api/v1/me/avatar", { credentials: "same-origin" });
    if (image.ok) {
      $("avatar-view").src = URL.createObjectURL(await image.blob());
      $("avatar-view").hidden = false;
      return;
    }
  }
  $("avatar-view").hidden = true;
}

const actions = {
  "refresh-me": refreshMe,
  async register() {
    report("reg-out", await call("/auth/register", {
      method: "POST",
      json: {
        loginName: $("reg-login").value.trim(), displayName: $("reg-name").value.trim(),
        password: $("reg-pass").value, role: $("reg-role").value
      }
    }));
  },
  async login() {
    const result = await call("/auth/login", {
      method: "POST",
      json: { loginName: $("login-name").value.trim(), password: $("login-pass").value }
    });
    $("login-pass").value = "";
    show("auth-out", result.body.code === "OK" ? "登录成功" : "登录失败，请检查账号、密码和审核状态。");
    if (result.body.code === "OK") {
      await refreshMe();
    }
  },
  async logout() {
    report("auth-out", await call("/auth/logout", { method: "POST" }));
    csrf = "";
    await refreshMe();
  },
  async profile() {
    report("me-out", await call("/me/profile", {
      method: "PATCH", json: { displayName: $("profile-name").value.trim() }
    }));
    await refreshMe();
  },
  async password() {
    report("me-out", await call("/me/password", {
      method: "PATCH",
      json: { oldPassword: $("pwd-old").value, newPassword: $("pwd-new").value }
    }));
    $("pwd-old").value = $("pwd-new").value = "";
    await refreshMe();
  },
  async avatar() {
    const file = $("avatar-file").files[0];
    if (!file) {
      show("me-out", "请先选择一张图片");
      return;
    }
    const form = new FormData();
    form.append("file", file);
    report("me-out", await call("/me/avatar", { method: "POST", body: form }));
    await refreshMe();
  },
  async "list-users"() {
    report("admin-out", await call("/admin/users"));
  },
  async approve() {
    report("admin-out", await call("/admin/users/" + $("target-id").value + "/review", {
      method: "POST", json: { approved: true }
    }));
  },
  async reject() {
    report("admin-out", await call("/admin/users/" + $("target-id").value + "/review", {
      method: "POST", json: { approved: false }
    }));
  },
  async disable() {
    report("admin-out", await call("/users/" + $("target-id").value + "/status", {
      method: "PATCH", json: { status: "DISABLED" }
    }));
  },
  async enable() {
    report("admin-out", await call("/users/" + $("target-id").value + "/status", {
      method: "PATCH", json: { status: "ACTIVE" }
    }));
  },
  async reset() {
    report("admin-out", await call("/admin/users/" + $("target-id").value + "/reset-password", {
      method: "POST"
    }));
  }
};

document.addEventListener("click", event => {
  const action = event.target.dataset.action;
  if (action && actions[action]) {
    Promise.resolve(actions[action]()).catch(error => show("me-out", String(error)));
  }
});

refreshMe();
