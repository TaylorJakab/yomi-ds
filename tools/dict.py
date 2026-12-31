"""Packs mecab-ipadic into one file that can be read straight from the APK. usage: dict.py IPADIC_DIR OUT"""
import sys,glob,csv,struct,re
import numpy as np
src,out=sys.argv[1:]
kj=re.compile('[\u4e00-\u9fff\u3400-\u4dbf々〆ヶ]')
best={}
def add(s,l,r,c,y):
    k=(s,l,r)
    if k not in best or best[k][0]>c: best[k]=(c,y)
for f in sorted(glob.glob(src+'/*.csv')):
    for row in csv.reader(open(f,encoding='euc-jp',newline='')):
        s,y=row[0],row[11] if len(row)>11 else ''
        if len(s)>30: continue
        y=''.join(chr(ord(c)-0x60) if 'ァ'<=c<='ヶ' else c for c in y) if kj.search(s) else ''
        if s=='手' and y=='しゅ': continue
        if y and not re.fullmatch('[ぁ-んゔー]+',y): y=''
        add(s,int(row[1]),int(row[2]),int(row[3]),y)
# Words from fantasy games that a newspaper-era dictionary lacks.
for w in ('祠 ほこら,厄災 やくさい,英傑 えいけつ,神獣 しんじゅう,退魔 たいま,勇導石 ゆうどうせき,大妖精 だいようせい,近衛 このえ,魔物 まもの,宝箱 たからばこ,妖精 ようせい,魔王 まおう,勇者 ゆうしゃ,賢者 けんじゃ,薬草 やくそう,宿屋 やどや,道具屋 どうぐや,武器屋 ぶきや,傷薬 きずぐすり,必殺技 ひっさつわざ,経験値 けいけんち,女神 めがみ,女神像 めがみぞう,古代 こだい,体力 たいりょく,試練 しれん,克服 こくふく'
# Numbers whose sound changes with what is being counted.
+ ',一人 ひとり,一人前 いちにんまえ,百年 ひゃくねん,千年 せんねん,一万年 いちまんねん,二人 ふたり,お一人 おひとり,お二人 おふたり,三百 さんびゃく,六百 ろっぴゃく,八百 はっぴゃく,三千 さんぜん,八千 はっせん,一本 いっぽん,三本 さんぼん,六本 ろっぽん,八本 はっぽん,十本 じゅっぽん,一匹 いっぴき,三匹 さんびき,六匹 ろっぴき,八匹 はっぴき,十匹 じゅっぴき,一回 いっかい,六回 ろっかい,八回 はっかい,十回 じゅっかい,一分 いっぷん,三分 さんぷん,六分 ろっぷん,十分 じゅうぶん,一歩 いっぽ,一体 いったい,一発 いっぱつ,一個 いっこ,六個 ろっこ,八個 はっこ,十個 じゅっこ,一階 いっかい,三階 さんがい,二日 ふつか,三日 みっか,四日 よっか,五日 いつか,六日 むいか,七日 なのか,八日 ようか,九日 ここのか,十日 とおか,二十日 はつか').split(','):
    s,y=w.split(); add(s,1285,1285,-6000 if s[-1] in '人百千本匹回分歩体発個階日年' or s=='一人前' else 2500,y)
ents={}
for (s,l,r),(c,y) in best.items(): ents.setdefault(s,[]).append((l,r,c,y))
def u16(s): return s.encode('utf-16-be')
keys=sorted(ents,key=u16)
chars=b'';so=[];eo=[];E=[];pool=bytearray();pi={}
buf=[];n=0
for k in keys:
    b=u16(k); so.append(n); buf.append(k.encode('utf-16-le')); n+=len(b)//2; eo.append(len(E))
    for l,r,c,y in ents[k]:
        if y not in pi: pi[y]=len(pool); pool+=bytes(0x5a if ch=='ー' else ord(ch)-0x3040 for ch in y)
        E.append((l,r,c,len(y),pi[y]))
so.append(n);eo.append(len(E));chars=b''.join(buf)
chars+=b'\0'*(-len(chars)%4)
lines=open(src+'/matrix.def'); M=int(next(lines).split()[0]); m=np.zeros(M*M,'<i2')
for x in lines:
    a,b,c=x.split(); m[int(a)*M+int(b)]=int(c)
with open(out,'wb') as f:
    parts=[np.array(so,'<i4').tobytes(),np.array(eo,'<i4').tobytes(),chars,b''.join(struct.pack('<HHhHi',*e) for e in E),m.tobytes(),bytes(pool)]
    off=4*8; h=[len(keys),M]
    for p in parts: h.append(off); off+=len(p)
    f.write(struct.pack('<8i',*h)); [f.write(p) for p in parts]
print(len(keys),len(E),off/1e6,'MB')
