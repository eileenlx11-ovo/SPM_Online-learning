const root = "https://github.com/eileenlx11-ovo/SPM_Online-learning/tree/main/src/main/";
const packages = ["platform","accounts","announcements","materials","assignments","quizzes","attempts","grades"];
const byId = id => document.getElementById(id);
const buttons = [];
let active;
let controller;
let lastResult;
let copyTimer;

async function loadModule(index) {
  controller?.abort();
  const request = new AbortController();
  controller = request;
  const folder = packages[index];
  const item = modules[index];
  active = index;
  buttons.forEach((button, i) => button.setAttribute("aria-pressed", i === index));
  byId("title").textContent = item.name;
  byId("detail").textContent = item.description;
  byId("path").removeAttribute("href");
  byId("path").textContent = item.path || "";
  if (item.path) byId("path").href = item.path;
  byId("java").href = root + "java/cn/spm/learning/" + folder;
  byId("web").href = root + "resources/static/" + folder;
  byId("status").textContent = "正在读取…";
  byId("status").className = "";
  byId("result").textContent = "";
  byId("copy").disabled = true;
  byId("copy").textContent = "复制结果";
  byId("run").disabled = !item.path;
  if (!item.path) {
    byId("status").textContent = "入口加载失败";
    byId("status").className = "failed";
    byId("result").textContent = "请检查 src/main/resources/static/" + folder + "/index.js，修复后刷新页面。";
    return;
  }
  try {
    const response = await fetch(item.path, { signal: request.signal });
    const body = await response.json();
    if (controller !== request) return;
    byId("status").textContent = response.status + "  " + body.code;
    byId("status").className = response.ok ? "ok" : "failed";
    lastResult = JSON.stringify(body, null, 2);
    byId("result").textContent = lastResult;
    byId("copy").disabled = false;
  } catch (error) {
    if (request.signal.aborted) return;
    byId("status").textContent = "请求失败";
    byId("status").className = "failed";
    byId("result").textContent = "请确认本地 Java 应用正在运行，再点“重新请求”。";
  }
}

byId("init").onclick = async () => {
  const output = byId("init-result");
  try {
    const result = await fetch("/api/v1/auth/init-admin", { method:"POST" });
    const { data, message } = await result.json();
    output.textContent = result.ok ? (data.adminPassword
      ? "请保存本次临时密码，刷新后不再显示。登录名 " + data.adminLoginName + "　密码 " + data.adminPassword
      : "本地管理员已初始化，请用之前的密码登录。") : message;
  } catch {
    output.textContent = "初始化失败，请检查本地服务。";
  }
};
byId("run").onclick = () => loadModule(active);
byId("copy").onclick = async () => {
  const button = byId("copy");
  try {
    await navigator.clipboard.writeText(lastResult);
    button.textContent = "已复制";
  } catch {
    button.textContent = "请手动复制";
  }
  clearTimeout(copyTimer);
  copyTimer = setTimeout(() => { button.textContent = "复制结果"; }, 1500);
};

const entries = await Promise.allSettled(packages.map(folder => import("/" + folder + "/index.js")));
const modules = entries.map((entry, i) => entry.value?.default?.path ? entry.value.default : {
  owner: "ABCDEFGH"[i], name: packages[i] + " 加载失败", description: "其他岗位可以继续联调。"
});
modules.forEach((item, index) => {
  const button = document.createElement("button");
  const badge = document.createElement("span");
  badge.textContent = item.owner;
  button.append(badge, item.name);
  button.onclick = () => {
    history.replaceState(null, "", "#" + packages[index]);
    loadModule(index);
  };
  byId("modules").append(button);
  buttons.push(button);
});
loadModule(Math.max(0, packages.indexOf(location.hash.slice(1))));
