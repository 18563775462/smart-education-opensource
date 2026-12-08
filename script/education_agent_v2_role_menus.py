"""按职责重建 Agent V2 联调账号的菜单、路由和按钮权限。

只操作本机 MySQL `ruoyi-vue-pro` 中租户 1 的测试角色：
  31104 学校管理员、31105 东校区管理员、31106 数学学科管理员、31107 任课教师。
学生 31108、家长 31109、知识索引维护 31110 只校验，不改写。

默认 dry-run，只有显式传入 --apply 才写入；写入前把现有 system_role_menu
备份到 .local/education/，并在提交后只失效受影响菜单的 role->menu 缓存。
"""

import argparse
import json
import os
import subprocess
from collections import defaultdict
from datetime import datetime

ROLE_IDS = {
    "admin": 31104,
    "campus": 31105,
    "subject": 31106,
    "teacher": 31107,
    "student": 31108,
    "parent": 31109,
    "index": 31110,
}
REWRITE_ROLES = ("admin", "campus", "subject", "teacher")
TENANT_ID = 1
OPERATOR = "200001"


MYSQL_HOST = os.environ.get("MYSQL_HOST", "127.0.0.1")
MYSQL_PORT = os.environ.get("MYSQL_PORT", "3306")
MYSQL_DATABASE = os.environ.get("MYSQL_DATABASE", "ruoyi-vue-pro")


def mysql(sql: str) -> str:
    env = os.environ.copy()
    if not env.get("MYSQL_PWD"):
        raise RuntimeError("需要设置 MYSQL_PWD 后才能读取业务库")
    result = subprocess.run(
        ["mysql", f"-h{MYSQL_HOST}", f"-P{MYSQL_PORT}", "-uroot",
         f"--database={MYSQL_DATABASE}",
         "--default-character-set=utf8mb4", "--batch", "--raw", "--skip-column-names"],
        input=sql, text=True, capture_output=True, check=False, env=env,
    )
    if result.returncode:
        raise RuntimeError("MySQL 操作失败: " + result.stderr.splitlines()[0])
    return result.stdout.strip()


def load_menus() -> dict[int, dict]:
    raw = mysql(
        "SELECT JSON_ARRAYAGG(JSON_OBJECT("
        "'id',id,'parent_id',parent_id,'type',type,'name',name,"
        "'permission',permission,'path',path,'sort',sort)) "
        "FROM system_menu WHERE deleted=0;"
    )
    rows = json.loads(raw)
    return {int(row["id"]): row for row in rows}


def build_tree(menus: dict[int, dict]) -> dict[int, list[dict]]:
    children: dict[int, list[dict]] = defaultdict(list)
    for menu in menus.values():
        children[int(menu["parent_id"])].append(menu)
    for values in children.values():
        values.sort(key=lambda item: (int(item["sort"]), int(item["id"])))
    return children


def subtree(menus: dict[int, dict], children: dict[int, list[dict]], root: int) -> set[int]:
    result: set[int] = set()
    stack = [root]
    while stack:
        current = stack.pop()
        if current not in menus:
            continue
        result.add(current)
        stack.extend(int(item["id"]) for item in children.get(current, []))
    return result


def ancestors(menus: dict[int, dict], menu_id: int) -> set[int]:
    result: set[int] = set()
    current = int(menus[menu_id]["parent_id"])
    while current and current in menus:
        result.add(current)
        current = int(menus[current]["parent_id"])
    return result


def buttons(
    menus: dict[int, dict], children: dict[int, list[dict]],
    page_id: int, rule: str | list[str],
) -> set[int]:
    if rule == "none":
        return set()
    page_buttons = [item for item in children.get(page_id, []) if item["type"] == 3]
    if rule == "all":
        return {int(item["id"]) for item in page_buttons}
    if rule == "query":
        # 只保留查询按钮；同页若有两个 Query（如成绩与逐题记录），两者都属于只读查询。
        return {
            int(item["id"]) for item in page_buttons
            if item["name"] == "Query"
            or str(item["permission"]) == str(menus[page_id]["permission"])
            or str(item["permission"]).endswith(":query")
        }
    selected = {int(item["id"]) for item in page_buttons if item["name"] in rule}
    missing = set(rule) - {item["name"] for item in page_buttons}
    if missing:
        raise RuntimeError(f"页面 {page_id} 缺少按钮: {sorted(missing)}")
    return selected


# 每个角色只保留完成其职责所需的页面和按钮。
# "all" 表示页面全部按钮，"none" 表示仅页面本身，列表表示按按钮名称选取。
ROLE_PAGES: dict[str, dict[int, str | list[str]]] = {
    "campus": {
        30001: "all",
        30103: "query", 30104: "query", 30106: "query",
        30107: ["Query", "Create", "Update"], 30108: "query", 30109: "query",
        30110: ["Query", "Create", "Update"], 30111: "query",
        30112: ["Query", "Create", "Update"], 30113: "query",
        30201: ["Query", "Create", "Update"],
        30301: "query", 30302: "query", 30303: "none",
        30305: ["Batch Query", "Batch Retry"], 31325: "all", 31326: "none",
        30401: "query", 30402: "query", 30403: "query",
        30404: ["Query", "Refresh"], 30405: "query",
        30503: ["Query", "Handle"],
        30601: ["Query", "Review"], 30602: ["Query", "Review"],
        30603: ["查询", "审核"], 30604: ["查询", "审核"],
        30605: ["查询", "审核"], 30606: ["查询", "审核"],
        30701: "query", 30702: ["Query", "Confirm"], 30703: ["Query", "Submit"],
        30704: "query", 30705: "query", 30706: "query",
        30707: "query", 30708: "query",
        30801: "query", 30802: "query", 30803: "query",
        30901: ["Query", "Review"], 30902: "query",
        31323: ["确认 Agent 排课草案"],
    },
    "subject": {
        30001: "all",
        30106: "query", 30107: "query", 30108: "query", 30109: "query",
        30110: "query", 30112: "query",
        30201: "query",
        30301: ["Query", "Create", "Update"],
        30302: ["Query", "Create", "Update", "Settle", "Sync"],
        30303: "none", 30305: "all", 31325: "query",
        31326: "none",
        30401: ["Query", "Create", "Update"],
        30402: ["Query", "Create", "Update", "Status", "Question Status"],
        30403: "query", 30404: ["Query", "Refresh"],
        30405: ["Query", "Create", "Update", "Progress", "Delete"],
        30802: "query",
        31323: "none",
    },
    "teacher": {
        30001: "all",
        30106: "query", 30107: "query", 30108: "query", 30109: "query",
        30110: "query", 30112: "query",
        30201: "query",
        31334: ["白板查询", "白板创建", "白板修改", "白板删除", "白板复制",
                "白板发布", "白板演示", "白板互动", "白板导出"],
        30301: ["Query", "Create", "Update"],
        30302: ["Query", "Create", "Update", "Settle", "Sync"],
        30303: "none", 30305: "all", 31325: "query", 31326: "none",
        30401: "query",
        30402: ["Query", "Create", "Update", "Status", "Question Status"],
        30403: ["Query", "Attempt", "Master Status"],
        30404: ["Query", "Refresh"],
        30405: ["Query", "Create", "Update", "Progress", "Complete", "Delete"],
        30601: "query", 30602: "query",
        30603: ["查询", "新增", "修改"],
        30604: ["查询", "新增", "修改"],
        30605: ["查询", "新增", "修改"],
        30606: ["查询"],
        30802: "query", 30901: "query", 30902: "query",
        31323: "none",
    },
}


def select_page_menus(
    menus: dict[int, dict], children: dict[int, list[dict]],
    pages: dict[int, str | list[str]],
) -> set[int]:
    result: set[int] = set()
    for page_id, rule in pages.items():
        if page_id not in menus:
            raise RuntimeError(f"菜单页面不存在: {page_id}")
        if menus[page_id]["type"] != 2:
            raise RuntimeError(f"菜单 {page_id} 不是页面类型")
        result.add(page_id)
        result.update(buttons(menus, children, page_id, rule))
        result.update(ancestors(menus, page_id))
    return result


def select_admin_menus(
    menus: dict[int, dict], children: dict[int, list[dict]],
) -> set[int]:
    # 学校管理员拥有学校级教育菜单。菜单表中以下页面在维护中的前端没有对应组件，
    # 不能分配，否则会生成空白路由：教育局、学校主档、学期、调课、作息、座位、升学档案。
    missing_views = (30101, 30102, 30105, 30202, 30203, 30204, 30304)
    selected = subtree(menus, children, 30000)
    for page_id in missing_views:
        selected -= subtree(menus, children, page_id)
    # 学校知识库维护入口：目录 + 知识库页面 + 查询/创建/更新/删除按钮。
    selected.update(subtree(menus, children, 2758) & subtree(menus, children, 2915))
    selected.add(2758)
    return selected


def role_menu_ids(
    name: str, menus: dict[int, dict], children: dict[int, list[dict]],
) -> set[int]:
    if name == "admin":
        return select_admin_menus(menus, children)
    return select_page_menus(menus, children, ROLE_PAGES[name])


def current_rows(role_ids: list[int]) -> list[tuple[int, int]]:
    raw = mysql(
        "SELECT JSON_ARRAYAGG(JSON_ARRAY(role_id,menu_id)) FROM system_role_menu "
        f"WHERE tenant_id={TENANT_ID} AND deleted=0 AND role_id IN ({','.join(map(str, role_ids))});"
    )
    return [(int(row[0]), int(row[1])) for row in (json.loads(raw) or [])]


def backup_sql(rows: list[tuple[int, int]]) -> str:
    lines = [
        "-- Agent V2 测试角色菜单回滚备份",
        f"-- 生成时间: {datetime.now().isoformat(timespec='seconds')}",
        "SET NAMES utf8mb4;",
    ]
    values = ",".join(
        f"({role_id},{menu_id},'{OPERATOR}','{OPERATOR}',0,{TENANT_ID})"
        for role_id, menu_id in rows
    )
    if values:
        lines.append(
            "INSERT INTO system_role_menu (role_id,menu_id,creator,updater,deleted,tenant_id) "
            f"VALUES {values};"
        )
    return "\n".join(lines) + "\n"


def apply_menus(selected: dict[int, set[int]]) -> None:
    values = ",".join(
        f"({role_id},{menu_id},'{OPERATOR}','{OPERATOR}',0,{TENANT_ID})"
        for role_id, menu_ids in selected.items()
        for menu_id in sorted(menu_ids)
    )
    role_ids = ",".join(str(role_id) for role_id in selected)
    mysql(
        "SET NAMES utf8mb4;\nSTART TRANSACTION;\n"
        f"DELETE FROM system_role_menu WHERE tenant_id={TENANT_ID} AND role_id IN ({role_ids});\n"
        "INSERT INTO system_role_menu (role_id,menu_id,creator,updater,deleted,tenant_id) "
        f"VALUES {values};\nCOMMIT;"
    )


def invalidate_cache(menu_ids: set[int]) -> str:
    if not menu_ids:
        return "no-menu"
    keys = ["menu_role_ids:1:" + str(menu_id) for menu_id in sorted(menu_ids)]
    result = subprocess.run(
        ["redis-cli", "-h", "127.0.0.1", "-n", "0", "UNLINK", *keys],
        text=True, capture_output=True, check=False,
    )
    return "ok" if result.returncode == 0 else "redis-unavailable"


def permissions(role_id: int) -> set[str]:
    raw = mysql(
        "SELECT JSON_ARRAYAGG(m.permission) FROM system_role_menu rm "
        "JOIN system_menu m ON m.id=rm.menu_id AND m.deleted=0 "
        f"WHERE rm.deleted=0 AND rm.tenant_id={TENANT_ID} AND rm.role_id={role_id};"
    )
    return set(json.loads(raw) or [])


def check_permissions(name: str, actual: set[str]) -> list[str]:
    required = {
        "admin": {
            "edu:agent:use", "ai:knowledge:query", "ai:knowledge:update",
            "edu:supervision:check-task:create", "edu:supervision:report-task:submit",
            "edu:schedule:timetable:create", "edu:report:psych-risk:query",
        },
        "campus": {
            "edu:agent:use", "edu:base:class:create", "edu:schedule:timetable:create",
            "edu:psych:warning:handle", "edu:supervision:report-task:submit",
            "edu:student-development:growth:review", "edu:report:score:query",
        },
        "subject": {
            "edu:agent:use", "edu:exam:exam:create", "edu:exam:score:settle",
            "edu:analysis:knowledge-point:create",
            "edu:analysis:question-bank:create",
            "edu:analysis:learning-plan:create", "edu:analysis:learning-plan:delete",
            "edu:report:score:query",
        },
        "teacher": {
            "edu:agent:use", "edu:exam:score:create", "edu:exam:exam:create",
            "edu:exam:grading-batch:start", "edu:analysis:question-bank:create",
            "edu:analysis:learning-plan:create", "edu:analysis:learning-plan:delete",
            "edu:whiteboard:present", "edu:whiteboard:delete",
        },
    }.get(name, set())
    forbidden = {
        "campus": {"edu:base:bureau:query", "edu:psych:treehole:query",
                   "edu:psych:treehole-audit-log:query"},
        "subject": {"edu:psych:assessment:query", "edu:supervision:check-task:query",
                    "edu:student-development:growth:query"},
        "teacher": {"edu:psych:assessment:query", "edu:psych:warning:query",
                    "edu:supervision:classroom-monitor:query",
                    "edu:analysis:question-bank:delete"},
    }.get(name, set())
    problems = []
    for permission in sorted(required - actual):
        problems.append(f"缺少 {permission}")
    for permission in sorted(forbidden & actual):
        problems.append(f"不应包含 {permission}")
    return problems


def check(name: str, role_id: int) -> list[str]:
    return check_permissions(name, permissions(role_id))


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true", help="实际写入；默认只演练")
    parser.add_argument("--skip-cache", action="store_true",
                        help="跳过本机 Redis 菜单缓存失效；用于远程库")
    args = parser.parse_args()

    menus = load_menus()
    children = build_tree(menus)
    selected = {
        ROLE_IDS[name]: role_menu_ids(name, menus, children)
        for name in REWRITE_ROLES
    }
    old_rows = current_rows(list(ROLE_IDS.values()))

    print(json.dumps({
        "mode": "apply" if args.apply else "dry-run",
        "roles": {
            name: {
                "roleId": ROLE_IDS[name],
                "menuCount": len(selected[ROLE_IDS[name]]),
                "problems": check_permissions(
                    name,
                    {str(menus[menu_id]["permission"]) for menu_id in selected[ROLE_IDS[name]]},
                ),
            }
            for name in REWRITE_ROLES
        },
        "unchanged": {
            name: sum(1 for role_id, _ in old_rows if role_id == ROLE_IDS[name])
            for name in ("student", "parent", "index")
        },
    }, ensure_ascii=False, indent=2))

    if not args.apply:
        return

    backup_dir = os.path.join(".local", "education")
    os.makedirs(backup_dir, exist_ok=True)
    backup_path = os.path.join(
        backup_dir, "role-menu-backup-" + datetime.now().strftime("%Y%m%d-%H%M%S") + ".sql"
    )
    with open(backup_path, "w", encoding="utf-8") as handle:
        handle.write(backup_sql(old_rows))

    apply_menus(selected)
    cache = "skipped" if args.skip_cache else invalidate_cache({
        menu_id for _, menu_id in old_rows
    } | {menu_id for values in selected.values() for menu_id in values})

    result = {
        "backup": backup_path,
        "cache": cache,
        "roles": {},
    }
    for name in REWRITE_ROLES:
        role_id = ROLE_IDS[name]
        problems = check(name, role_id)
        result["roles"][name] = {
            "roleId": role_id,
            "menuCount": len(selected[role_id]),
            "problems": problems,
        }
    print(json.dumps(result, ensure_ascii=False, indent=2))
    if any(item["problems"] for item in result["roles"].values()):
        raise SystemExit(1)


if __name__ == "__main__":
    main()
