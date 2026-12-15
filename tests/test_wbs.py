"""按第一周周报图 1 检查 README 的分工与验收清单。"""
import re
import unittest
from pathlib import Path


# 依次对应访客 / 公共、学生、教师、预置管理员的各功能组。
GROUPS = (
    ("课程介绍 教学团队 课程公告", "学生注册 教师注册 学生登录 教师登录 管理员登录",
     "公告列表 公告详情弹窗", "操作指南 常见问题 关于我们"),
    ("按章浏览课件 PDF在线预览 下载课件 章节完成标记 学习时长记录 上次位置续看",
     "查看作业 文件提交 提交记录 查看教师评语", "查看测验列表 查看测验要求 作答并暂存 提交试卷",
     "错题自动归集 错题反复练习 查看个人成绩 查看历史成绩 查看评分详情",
     "修改密码 修改头像 修改个人资料"),
    ("发布公告 更新公告 删除公告 公告实时同步", "课件列表 按章上传课件 更新维护课件 删除课件",
     "发布作业 设置截止时间 批量下载提交文件 作业评分与评语",
     "题库录入与维护 配置题型 设置题目难度 按知识点组卷 发布测验 防作弊配置",
     "批改测验题目 成绩汇总与明细 成绩发布 导出成绩CSV 学情统计仪表盘"),
    ("预置管理员登录 注册审核 查看账号状态 启用/禁用账号 重置学生密码 重置教师密码",
     "新建课程 课程信息维护 归档课程", "编辑异常公告 下线异常公告 查看维护记录 登录日志 内容操作日志"),
)


class TestScope(unittest.TestCase):
    def test_week_one_wbs(self):
        expected = {
            f"1.{role}.{group}.{i}": name
            for role, groups in enumerate(GROUPS, 1)
            for group, items in enumerate(groups, 1)
            for i, name in enumerate(items.split(), 1)
        }
        text = (Path(__file__).resolve().parents[1] / "README.md").read_text(encoding="utf-8")
        seen, owners = {}, []
        for block in re.findall(r"<details>(.*?)</details>", text, re.S):
            heading = re.search(r"<summary>([A-H]) .*?（(\d+) 项，([A-H]) 复测）", block)
            if not heading:
                continue
            owner, count, reviewer = heading.groups()
            owners.append(owner)
            self.assertNotEqual(owner, reviewer, f"{owner} 需由另一人复测")
            rows = re.findall(r"^\| *(\d+(?:\.\d+){3}) *\|([^|\n]+)\|([^|\n]*)\|", block, re.M)
            self.assertEqual(int(count), len(rows), f"核对 {owner} 的条目数和表格格式")
            for code, name, check in rows:
                self.assertNotIn(code, seen, f"{code} 重复，请只保留一个负责人")
                self.assertTrue(check.strip(), f"{code} 请补充验收步骤和通过标准")
                seen[code] = name.replace(" ", "")
        self.assertCountEqual(owners, "ABCDEFGH", "请为 A 至 H 各保留一个验收区")
        self.assertCountEqual(seen.items(), expected.items(), "请按第一周 WBS 恢复缺失或变更的编号和功能")


if __name__ == "__main__":
    unittest.main()
