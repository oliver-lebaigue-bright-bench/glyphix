#!/usr/bin/env python3
"""Collect actual restored runtime notices; fail closed for an unidentified license."""
import json
import pathlib
import shutil
import sys
import xml.etree.ElementTree as ET

assets_path, deps_path, project_license, output = map(pathlib.Path, sys.argv[1:])
assets=json.loads(assets_path.read_text())
deps=json.loads(deps_path.read_text())
output.mkdir(parents=True,exist_ok=True)
notices=output/"licenses"; notices.mkdir(exist_ok=True)
cache_paths=list(map(pathlib.Path,assets["packageFolders"]))
mit_body=project_license.read_text().split("Permission is hereby granted",1)[1]
mit_body="Permission is hereby granted"+mit_body
inventory=[]

def get_field(xml,name):
 el=xml.find(".//{*}"+name)
 return (el.text or "").strip() if el is not None else ""

for name,version_info in sorted(deps["libraries"].items()):
 if version_info.get("type")=="project" or name.startswith("GlyphixDesktopCompanion/"): continue
 if name.startswith("Avalonia.BuildServices/"): continue  # build-only, no shipped runtime component
 actual=name.removeprefix("runtimepack.")
 ident,version=actual.split("/",1)
 candidates=[p/ident.lower()/version.lower() for p in cache_paths]
 folder=next((x for x in candidates if x.is_dir()),None)
 if folder is None: raise SystemExit("Missing runtime package metadata: "+actual)
 meta=next(folder.glob("*.nuspec"),None)
 if meta is None: raise SystemExit("Missing package specification: "+actual)
 xml=ET.parse(meta).getroot()
 license_value=get_field(xml,"license")
 copyright_value=get_field(xml,"copyright")
 authors=get_field(xml,"authors")
 target=notices/(ident+"-"+version); target.mkdir(exist_ok=True)
 license_files=[]
 for f in folder.iterdir():
  if f.is_file() and any(word in f.name.lower() for word in ("license","notices","notice","copying")):
   shutil.copyfile(f,target/f.name)
   license_files.append(f.name)
 if not license_files:
  if license_value != "MIT" or not copyright_value:
   raise SystemExit("No distributable licence text and attribution found for "+actual)
  (target/"LICENSE.txt").write_text("MIT License\n"+copyright_value+"\n\n"+mit_body)
  license_files.append("LICENSE.txt")
 inventory.append(f"{ident} {version} — {license_value or 'see supplied license'}; authors: {authors or 'see notice'}; notices: {'; '.join(license_files)}")
(output/"THIRD-PARTY-NOTICES.txt").write_text("Runtime package inventory, as resolved and published by .NET.\n\n"+"\n".join(inventory)+"\n\nInter font: see licenses/Inter-OFL.txt.\n")
