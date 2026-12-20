"""备份 MySQL 和上传目录，或恢复到另一个空库、全新文件目录。"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess


def mysql(tool, *extra, **streams):
    env = os.environ.copy()
    name = env["SPM_DB_NAME"]
    if not re.fullmatch(r"[a-zA-Z0-9_]+", name):
        raise ValueError("请使用仅含英文、数字和下划线的数据库名")
    env["MYSQL_PWD"] = env.pop("SPM_DB_PASSWORD")
    command = [str(Path(env.get("MYSQL_BIN", "")) / tool), "--no-defaults", "--protocol=TCP",
               "--host=" + env.get("SPM_DB_HOST", "127.0.0.1"), "--port=" + env.get("SPM_DB_PORT", "3306"),
               "--user=" + env["SPM_DB_USER"], "--default-character-set=utf8mb4", *extra, name]
    return subprocess.run(command, check=True, env=env, **streams)


def inventory(root):
    checksums = {}
    for path in [root / "database.sql", *sorted((root / "files").rglob("*"))]:
        if path.is_symlink():
            raise ValueError("备份中不得含符号链接")
        if path.is_file():
            with path.open("rb") as stream:
                checksums[path.relative_to(root).as_posix()] = hashlib.file_digest(stream, "sha256").hexdigest()
    return checksums


def backup(dest, storage):
    if not storage.is_dir() or storage in dest.parents or dest == storage:
        raise ValueError("请先确认上传目录存在，并选择目录以外的新备份位置")
    dest.mkdir(parents=True, exist_ok=False)
    with (dest / "database.sql").open("xb") as output:
        mysql("mysqldump", "--single-transaction", "--skip-lock-tables", "--no-tablespaces",
              "--skip-add-drop-table", "--set-gtid-purged=OFF", "--hex-blob", stdout=output)
    shutil.copytree(storage, dest / "files", symlinks=True)
    (dest / "sha256.json").write_text(json.dumps(inventory(dest), indent=2), encoding="utf-8")
    print("备份完成", dest)


def restore(src, storage):
    if storage.exists() or src in storage.parents:
        raise ValueError("恢复必须指定新的上传目录，且不得放在备份内")
    expected = json.loads((src / "sha256.json").read_text(encoding="utf-8"))
    if "database.sql" not in expected or inventory(src) != expected:
        raise ValueError("备份校验失败，请重新选择完整备份")
    if mysql("mysql", "-BN", "-e", "SHOW TABLES", stdout=subprocess.PIPE).stdout.strip():
        raise ValueError("目标库非空，已取消恢复。请使用独立空库")
    shutil.copytree(src / "files", storage)
    with (src / "database.sql").open("rb") as sql:
        mysql("mysql", "--binary-mode", stdin=sql)
    print("恢复完成", os.environ["SPM_DB_NAME"], storage)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("operation", choices=("backup", "restore"))
    parser.add_argument("directory", type=Path)
    args = parser.parse_args()
    operation = backup if args.operation == "backup" else restore
    operation(args.directory.resolve(), Path(os.environ["SPM_STORAGE_ROOT"]).resolve())
