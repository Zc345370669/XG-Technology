#!/usr/bin/env python3
"""把关闭的旧世界复制为独立备份和融合验证副本。原目录只读。"""

import argparse
import hashlib
import json
import shutil
import tempfile
from pathlib import Path


def manifest(root: Path) -> dict[str, str]:
    result = {}
    for path in sorted(root.rglob("*")):
        if path.is_symlink():
            raise ValueError(f"存档含有符号链接，无法保证独立备份: {path}")
        if path.is_file() and path.relative_to(root).as_posix() != "session.lock":
            with path.open("rb") as source:
                result[path.relative_to(root).as_posix()] = hashlib.file_digest(source, "sha256").hexdigest()
    return result


def stage(world: Path, destination: Path) -> None:
    world = world.resolve(strict=True)
    destination = destination.resolve()
    if not (world / "level.dat").is_file():
        raise ValueError("给定目录中没有 level.dat")
    if destination == world or destination.is_relative_to(world) or destination.exists():
        raise ValueError("请选择旧存档目录之外的一个新目录")
    destination.parent.mkdir(parents=True, exist_ok=True)
    staging = Path(tempfile.mkdtemp(prefix="arglasses-migration-", dir=destination.parent))
    try:
        original = manifest(world)
        for part in ("original-backup", "fusion-world"):
            shutil.copytree(world, staging / part, ignore=lambda folder, names:
                            {"session.lock"} if Path(folder) == world else set())
            if manifest(staging / part) != original:
                raise ValueError(f"存档副本校验失败: {part}")
        if manifest(world) != original:
            raise ValueError("复制时原始存档发生变化，请关闭游戏和服务器")
        (staging / "SHA256.json").write_text(json.dumps(original, ensure_ascii=False, indent=2) + "\n",
                                              encoding="utf-8")
        if destination.exists():
            raise ValueError("目标目录已存在")
        staging.rename(destination)
    finally:
        if staging.exists():
            shutil.rmtree(staging)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("world", type=Path)
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    stage(args.world, args.destination)
    print(args.destination / "fusion-world")


if __name__ == "__main__":
    main()
