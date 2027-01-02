"""Gera app/src/main/assets/mundo.bin a partir do Natural Earth (domínio público), na projeção de Robinson.

Os dados estão em github.com/nvkelso/natural-earth-vector (geojson/).
uso: mapa.py ne_50m_admin_0_countries.geojson saida.bin
Formato (big endian): u16 países; para cada um: 2 letras do código (ou espaços), i16 x e y do centro; e, para os dois níveis de
detalhe, u16 contornos e, em cada um, u16 pontos e os pontos em i16. No fim, as linhas da grade no mesmo formato; a primeira
é o contorno do mundo. Uma unidade é 1/32000 da meia largura do mapa.
"""
import json, struct, sys
X=[1,.9986,.9954,.99,.9822,.973,.96,.9427,.9216,.8962,.8679,.835,.7986,.7597,.7186,.6732,.6213,.5722,.5322]
Y=[0,.062,.124,.186,.248,.31,.372,.434,.4958,.5571,.6176,.6769,.7346,.7903,.8435,.8936,.9394,.9761,1]
def project(lon,lat):
    a=abs(lat)/5; i=min(int(a),17); f=a-i
    def curve(t):  # Catmull-Rom entre os valores da tabela
        p=[t[max(i-1,0)] if i else (t[1] if t is X else -t[1]),t[i],t[i+1],t[min(i+2,18)]]
        return p[1]+.5*f*(p[2]-p[0]+f*(2*p[0]-5*p[1]+4*p[2]-p[3]+f*(3*(p[1]-p[2])+p[3]-p[0])))
    return curve(X)*lon/180, -curve(Y)*(1 if lat>=0 else -1)*(1.3523/(.8487*3.141592653589793))
def simplify(pts,tol):
    if len(pts)<5: return pts
    keep=[False]*len(pts); far=max(range(len(pts)),key=lambda i:(pts[i][0]-pts[0][0])**2+(pts[i][1]-pts[0][1])**2)
    keep[0]=keep[far]=keep[-1]=True; stack=[(0,far),(far,len(pts)-1)]
    while stack:
        a,b=stack.pop()
        if b-a<2: continue
        (x1,y1),(x2,y2)=pts[a],pts[b]; dx,dy=x2-x1,y2-y1; n=dx*dx+dy*dy; best=-1;at=0
        for i in range(a+1,b):
            px,py=pts[i][0]-x1,pts[i][1]-y1
            t=max(0,min(1,(px*dx+py*dy)/n)) if n else 0
            d=(px-t*dx)**2+(py-t*dy)**2
            if d>best: best,at=d,i
        if best>tol*tol: keep[at]=True; stack+=[(a,at),(at,b)]
    return [p for p,k in zip(pts,keep) if k]
def area(r): return abs(sum(a[0]*b[1]-b[0]*a[1] for a,b in zip(r,r[1:]+r[:1])))/2
FIX={'Somaliland':'SO','N. Cyprus':'CY','Siachen Glacier':'  '}
data=json.load(open(sys.argv[1])); land={}
for f in data['features']:
    p=f['properties']; code=p['ISO_A2_EH'] if len(p['ISO_A2_EH'])==2 else FIX[p['NAME']]
    g=f['geometry']; polys=g['coordinates'] if g['type']=='MultiPolygon' else [g['coordinates']]
    main=p['ISO_A2']!='-99' or p['NAME'] in('Norway','France','Kosovo')
    c=land.setdefault(code,{'label':None,'rings':[]})
    if main or c['label'] is None: c['label']=(p['LABEL_X'],p['LABEL_Y'])
    for poly in polys: c['rings']+=poly
# A Crimeia é parte da Ucrânia para a ONU e para o Brasil; o Natural Earth mostra quem a ocupa.
crimea=[r for r in land['RU']['rings'] if all(32<x<37 and 44<y<46.5 for x,y in r)]
assert crimea
land['RU']['rings']=[r for r in land['RU']['rings'] if r not in crimea]; land['UA']['rings']+=crimea
out=struct.pack('>H',len(land)); total=[0,0]
for code,c in sorted(land.items()):
    q=lambda p:(round(p[0]*32000),round(p[1]*32000))
    out+=code.encode().ljust(2)+struct.pack('>hh',*q(project(*c['label'])))
    rings=[[project(*p) for p in r] for r in c['rings']]; biggest=max(rings,key=area)
    for level,(tol,least) in enumerate(((.0009,.000004),(.00016,.00000002))):
        kept=[]
        for r in rings:
            if r is not biggest and area(r)<least: continue
            s=[q(p) for p in simplify(r,tol if r is not biggest or area(r)>.00002 else .00005)]
            s=[p for i,p in enumerate(s) if i==0 or p!=s[i-1]]
            if s and s[0]==s[-1]: s.pop()
            if len(s)>2: kept.append(s)
        out+=struct.pack('>H',len(kept))
        for s in kept: total[level]+=len(s); out+=struct.pack('>H',len(s))+b''.join(struct.pack('>hh',*p) for p in s)
lines=[[(-180,y) for y in range(-90,91,3)]+[(180,y) for y in range(90,-91,-3)]]
lines+=[[(x,y) for y in range(-90,91,3)] for x in range(-150,151,30)]+[[(-180,y),(180,y)] for y in range(-60,61,30)]
out+=struct.pack('>H',len(lines))
for l in lines: out+=struct.pack('>H',len(l))+b''.join(struct.pack('>hh',*q(project(*p))) for p in l)
open(sys.argv[2],'wb').write(out); print(len(land),'países',total,len(out),'bytes')
