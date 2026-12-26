"""Structural pack checks, with optional official metadata/alpha cross-check."""
from pathlib import Path
from PIL import Image,ImageChops
from uuid import UUID
import argparse,json,zipfile,hashlib
from io import BytesIO
BASE=Path(__file__).resolve().parents[1]
P=BASE/'pack'
parser=argparse.ArgumentParser()
parser.add_argument('--reference',type=Path,help='Optional downloaded v1.26.60.5 texture references; never copied to pack')
parser.add_argument('--previous',type=Path,help='Optional prior 0.6 archive to verify old glyphs and native textures unchanged')
parser.add_argument('--out',type=Path,required=True,help='Create deterministic .mcpack output at this path')
args=parser.parse_args()
manifest=json.loads((P/'manifest.json').read_text())
assert manifest['format_version']==2
assert UUID(manifest['header']['uuid'])==UUID('5721de12-c04e-4d61-b954-dcf3bcbdffe8')
assert UUID(manifest['modules'][0]['uuid'])==UUID('63351d98-2dc4-4f89-ada5-737a785a0d58')
assert manifest['header']['version']==manifest['modules'][0]['version']==[1,0,1]
assert manifest['modules'][0]['type']=='resources'
atlas=Image.open(P/'font/glyph_E3.png').convert('RGBA')
assert atlas.size==(512,512)
for i in range(256):
 x=(i%16)*32;y=(i//16)*32;crop=atlas.crop((x,y,x+32,y+32)).getchannel('A')
 assert bool(crop.getbbox())==(i<64),f'bad glyph U+{0xE300+i:04X}'
 if i<32:
  (l,t,r,b)=crop.getbbox();assert 0<l<r<32 and 0<t<b<32,'glyph tile overflow'
 elif i<64:
  (l,t,r,b)=crop.getbbox()
  assert 0<l<=3 and r<=15 and 0<r-l<=14 and 0<b-t<=14 and abs(t+b-32)<=2,f'U+{0xE300+i:04X} compact geometry invalid: {(l,t,r,b)}'
assert (P/'font/glyph_E2.png').exists()==False
expected={
   'hotbar_start_cap':(1,22),'hotbar_end_cap':(1,22),'selected_hotbar_slot':(24,24),'pocket_ui_highlight_slot':(24,24),
   'pocket_ui_highlight_selected_slot':(16,16),'highlight_slot':(1,1),'slot_enabled_pocket':(28,28),'item_cell':(16,16),'cell_image':(10,10),
   'background_panel':(16,16),'dialog_background_opaque':(16,16),'header_bar':(5,8),'panel_outline':(4,4),'dark_bg':(3,3),
   **{f'hotbar_{i}':(20,22) for i in range(9)}}
assert len(expected)==23
UI=P/'textures/ui'
assert set(f.stem for f in UI.glob('*.png'))==set(expected)
for name,size in expected.items():
 f=UI/f'{name}.png';a=Image.open(f).convert('RGBA');assert a.size==size,name
 if args.reference:
  r=Image.open(args.reference/f.name).convert('RGBA')
  assert a.size==r.size,name
  assert ImageChops.difference(a.getchannel('A'),r.getchannel('A')).getbbox() is None,name+' alpha mismatch'
  assert a.tobytes()!=r.tobytes(),name+' unchanged pixels'
for f in UI.glob('*.json'):
 d=json.loads(f.read_text());assert set(d)=={'nineslice_size','base_size'}
 assert f.stem in expected
 if args.reference:assert json.loads((args.reference/f.name).read_text())==d,f.name
if args.previous:
 with zipfile.ZipFile(args.previous) as old:
  prev_atlas=Image.open(BytesIO(old.read('font/glyph_E3.png'))).convert('RGBA')
  assert prev_atlas.crop((0,0,512,64)).tobytes()==atlas.crop((0,0,512,64)).tobytes(),'Large glyph cells changed'
  for f in UI.iterdir():assert f.read_bytes()==old.read('textures/ui/'+f.name),'Native UI changed: '+f.name
assert not (P/'ui').exists(),'No UI layout replacement allowed'
assert Image.open(P/'pack_icon.png').size==(256,256)
files=sorted(p for p in P.rglob('*') if p.is_file())
args.out.parent.mkdir(parents=True,exist_ok=True)
with zipfile.ZipFile(args.out,'w',zipfile.ZIP_DEFLATED,compresslevel=9) as z:
 for f in files:
  i=zipfile.ZipInfo(f.relative_to(P).as_posix(),(2026,1,1,0,0,0))
  i.compress_type=zipfile.ZIP_DEFLATED;i.external_attr=0o644<<16
  z.writestr(i,f.read_bytes(),compress_type=zipfile.ZIP_DEFLATED,compresslevel=9)
with zipfile.ZipFile(args.out) as z:
 assert z.testzip() is None and len(z.namelist())==len(set(z.namelist()))==len(files)
 assert 'manifest.json' in z.namelist()
print(f'VALID {args.out.name}: {len(files)} files; 32 full + 32 compact glyphs (≤14 px); 23 UI texture sizes/alpha checked; {len(list(UI.glob("*.json")))} native nine-slice sidecars; SHA256 {hashlib.sha256(args.out.read_bytes()).hexdigest()}')
