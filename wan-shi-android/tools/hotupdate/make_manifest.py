#!/usr/bin/env python3
"""生成签名 manifest.json + 内容包。私钥只从环境变量/受限文件读，绝不进仓库。
用法: WANSHI_HOTUPDATE_PRIVATE_KEY=~/.config/wanshi-hotupdate/private.pem \
 python3 make_manifest.py --content-dir DIR --content-version N --base-url https://.../ --apk wanshi.apk --apk-version-code N --out dist/
托管: 将 dist/ 内容上传到公开仓库 wanshi-updates (raw) 或 Release，manifest.json 放仓库根。"""
import argparse, hashlib, json, os, subprocess, zipfile, base64, pathlib
def sha(p): return hashlib.sha256(pathlib.Path(p).read_bytes()).hexdigest()
ap=argparse.ArgumentParser(); ap.add_argument('--content-dir'); ap.add_argument('--content-version',type=int,default=1)
ap.add_argument('--base-url',required=True); ap.add_argument('--apk'); ap.add_argument('--apk-version-code',type=int,default=0)
ap.add_argument('--apk-version-name',default=''); ap.add_argument('--release-notes',default='',help='分号分隔的更新说明，弹窗展示'); ap.add_argument('--out',default='dist'); a=ap.parse_args()
out=pathlib.Path(a.out); out.mkdir(parents=True,exist_ok=True); base=a.base_url.rstrip('/')+'/'
pkgs=[]
if a.content_dir:
 z=out/f'content-v{a.content_version}.zip'
 with zipfile.ZipFile(z,'w',zipfile.ZIP_DEFLATED) as zz:
  for p in sorted(pathlib.Path(a.content_dir).rglob('*')):
   if p.is_file(): zz.write(p,p.relative_to(a.content_dir))
 pkgs.append({"id":"content","version":a.content_version,"kind":"content","url":base+z.name,"size":z.stat().st_size,"sha256":sha(z),"required":True})
m={"schema_version":1,"channel":"stable","content_version":a.content_version,"asset_version":a.content_version,
"minimum_client_version":1,"maximum_client_version":9999,"release_notes":[x for x in a.release_notes.split(";") if x],"packages":pkgs,
"signature":{"key_id":"wanshi-release-1","value":""}}
if a.apk:
 p=pathlib.Path(a.apk); m["apk"]={"version_code":a.apk_version_code,"version_name":a.apk_version_name,"url":base+p.name,"size":p.stat().st_size,"sha256":sha(p)}
text=json.dumps(m,ensure_ascii=False,indent=2)
key=os.environ.get('WANSHI_HOTUPDATE_PRIVATE_KEY',os.path.expanduser('~/.config/wanshi-hotupdate/private.pem'))
if pathlib.Path(key).exists():
 sig=subprocess.run(['openssl','dgst','-sha256','-sign',key],input=text.encode(),capture_output=True,check=True).stdout
 m["signature"]["value"]=base64.b64encode(sig).decode(); text=json.dumps(m,ensure_ascii=False,indent=2)
(out/'manifest.json').write_text(text); print(out/'manifest.json')
