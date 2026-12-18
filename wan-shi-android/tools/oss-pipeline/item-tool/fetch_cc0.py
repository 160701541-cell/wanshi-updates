#!/usr/bin/env python3
"""CC0开源资产抓取+许可证清单。只收CC0/明确可商用再分发。
来源筛选(2026-12-18核查):
- Poly Haven: 全站CC0(https://polyhaven.com/license) -> 采用:中式茶桌/圈椅/木箱/木灯笼/旧书架/中式条案,glTF 1K
- ambientCG: 全站CC0 1.0(https://docs.ambientcg.com/license/) -> 采用:PBR材质1K-JPG(木板/砖/灰泥/屋瓦)
- Kenney: CC0(Furniture Kit等) -> 未采用:现代扁平低模风与中式写实拼贴感强,仅登记备选
- Quaternius: 多数包CC0但新包QAL(禁再分发资产本身),逐包核查成本高+itch手动下载 -> 未采用
- OpenGameArt: 逐件混合许可(CC0/CC-BY/CC-BY-SA/OGA-BY/GPL) -> 未采用:只收CC0需逐件审,本批无合适中式物品
下载到 cc0_cache/(不入仓,见.gitignore),清单 cc0_sources.json 记录URL+许可证+sha256。"""
import hashlib, json, os, urllib.request, zipfile, io

BASE = os.path.dirname(os.path.abspath(__file__))
CACHE = os.path.join(BASE, "cc0_cache")
UA = {"User-Agent": "wanshi-item-tool/1.0 (CC0 asset fetch)"}
PH_MODELS = ["chinese_tea_table", "chinese_armchair", "chinese_console_table",
             "wooden_crate_02", "wooden_lantern_01", "wooden_bookshelf_worn"]
ACG_MATS = ["Planks037A", "Bricks097", "Plaster001", "RoofingTiles013A", "Fabric086"]

def get(url):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=120) as r:
        return r.read()

def sha(b): return hashlib.sha256(b).hexdigest()

def main():
    os.makedirs(CACHE, exist_ok=True)
    sources = {"license_policy": "CC0 only", "checked": "2026-12-18", "assets": [],
               "screening": [
                   {"source": "Poly Haven", "license": "CC0", "license_url": "https://polyhaven.com/license", "used": True},
                   {"source": "ambientCG", "license": "CC0 1.0", "license_url": "https://docs.ambientcg.com/license/", "used": True},
                   {"source": "Kenney", "license": "CC0", "license_url": "https://kenney.nl/assets/furniture-kit", "used": False,
                    "reason": "现代扁平低模,与中式写实风格拼贴;登记备选"},
                   {"source": "Quaternius", "license": "per-pack CC0 or QAL", "license_url": "https://quaternius.com/license.html", "used": False,
                    "reason": "QAL包禁再分发资产本身,逐包核查+itch手动下载,本批不用"},
                   {"source": "OpenGameArt", "license": "per-asset mixed CC0/CC-BY/CC-BY-SA/OGA-BY/GPL",
                    "license_url": "https://opengameart.org/content/faq", "used": False,
                    "reason": "逐件混合许可,只收CC0需逐件审,本批无合适中式物品"}]}
    for mid in PH_MODELS:
        files = json.loads(get(f"https://api.polyhaven.com/files/{mid}"))
        g = files["gltf"]["1k"]["gltf"]
        d = os.path.join(CACHE, mid); os.makedirs(os.path.join(d, "textures"), exist_ok=True)
        entries = [(os.path.basename(g["url"]), g["url"], g.get("md5"))]
        for name, info in g.get("include", {}).items():
            entries.append((name, info["url"], info.get("md5")))
        rec = {"id": mid, "kind": "model", "source": "Poly Haven", "license": "CC0",
               "page_url": f"https://polyhaven.com/a/{mid}", "files": []}
        for name, url, md5 in entries:
            path = os.path.join(d, name)
            if not os.path.exists(path):
                data = get(url); open(path, "wb").write(data)
            data = open(path, "rb").read()
            rec["files"].append({"file": name, "url": url, "bytes": len(data),
                                 "sha256": sha(data), "md5_official": md5})
            print(mid, name, len(data))
        sources["assets"].append(rec)
    for aid in ACG_MATS:
        url = f"https://ambientcg.com/get?file={aid}_1K-JPG.zip"
        d = os.path.join(CACHE, aid); os.makedirs(d, exist_ok=True)
        marker = os.path.join(d, ".zip_sha256")
        if not os.path.exists(marker):
            data = get(url)
            z = zipfile.ZipFile(io.BytesIO(data))
            keep = [n for n in z.namelist() if any(k in n for k in ("_Color", "_Roughness", "_NormalGL"))]
            for n in keep:
                open(os.path.join(d, os.path.basename(n)), "wb").write(z.read(n))
            open(marker, "w").write(sha(data) + f" {len(data)}")
            print(aid, "zip", len(data), keep)
        zsha, zsize = open(marker).read().split()
        rec = {"id": aid, "kind": "material_1k_jpg", "source": "ambientCG", "license": "CC0 1.0",
               "page_url": f"https://ambientcg.com/view?id={aid}", "download_url": url,
               "zip_bytes": int(zsize), "zip_sha256": zsha, "files": []}
        for n in sorted(os.listdir(d)):
            if n.startswith("."): continue
            data = open(os.path.join(d, n), "rb").read()
            rec["files"].append({"file": n, "bytes": len(data), "sha256": sha(data)})
        sources["assets"].append(rec)
    json.dump(sources, open(os.path.join(BASE, "cc0_sources.json"), "w"),
              ensure_ascii=False, indent=1)
    print("CC0_FETCH_DONE", len(sources["assets"]))

if __name__ == "__main__":
    main()
