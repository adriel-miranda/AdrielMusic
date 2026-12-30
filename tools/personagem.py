# O personagem das conquistas: 11 estágios, desenhados em camadas em um quadro de 240 x 240.
# "python3 tools/personagem.py" grava app/src/main/assets/personagem.json, usado pelo celular e pelo programa do Windows.
# Cada camada: (caminho, cor). Cor "vi>mg" é um degradê de cima para baixo; "@0.3" é a opacidade; "!olho" pisca e "!brilho" pulsa na animação; "|3" é contorno com essa espessura.
import math
C=120
def circ(x,y,r,ry=None):
    ry=ry or r
    return f"M{x-r:g} {y:g}a{r:g} {ry:g} 0 1 0 {2*r:g} 0a{r:g} {ry:g} 0 1 0 {-2*r:g} 0z"
def poly(*p): return "M"+"L".join(f"{x:g} {y:g}" for x,y in p)+"z"
def mir(p):  # espelha um caminho absoluto feito só de M L C Q z
    out=[];n=0;num='';
    import re
    for t in re.findall(r'[MLCQz]|-?\d+\.?\d*',p):
        if t in 'MLCQz': out.append(t);n=0
        else:
            out.append(f"{240-float(t):g}" if n%2==0 else t);n+=1
    return ' '.join(out)
def star(x,y,r,q=.32,n=4,rot=0):
    pts=[]
    for i in range(2*n):
        a=math.pi*i/n-math.pi/2+rot; k=r if i%2==0 else r*q
        pts.append((round(x+k*math.cos(a),1),round(y+k*math.sin(a),1)))
    return poly(*pts)
def note(x,y,s=1): # colcheia
    return [(circ(x,y,6*s,4.6*s),None),(f"M{x+3.4*s:g} {y:g}L{x+3.4*s:g} {y-22*s:g}C{x+6*s:g} {y-15*s:g} {x+14*s:g} {y-16*s:g} {x+12*s:g} {y-5*s:g}C{x+11*s:g} {y-11*s:g} {x+6*s:g} {y-10*s:g} {x+6*s:g} {y-11*s:g}L{x+6*s:g} {y:g}z",None)]
def notes(l,col,tag="!brilho"): return [(p,col+tag) for x,y,s in l for p,_ in note(x,y,s)]

BODY="M120 74C156 74 180 104 180 144C180 184 154 206 120 206C86 206 60 184 60 144C60 104 84 74 120 74z"
def body(c="pu>vi",big=False):
    l=[(BODY,c),("M120 206C154 206 180 184 180 144C180 138 179 132 178 127C172 168 150 190 116 192C98 193 82 188 70 178C81 196 99 206 120 206z","ni@0.28"),
       ("M84 104C92 91 104 85 116 84C104 92 95 102 91 116C86 116 82 111 84 104z","wh@0.3")]
    return l
def feet(c="vi>in"): return [(circ(97,206,17,9),c),(circ(143,206,17,9),c)]
def eyes(mood):
    y=134
    if mood=='sleep': return [("M88 134C92 141 104 141 108 134","ni|5"),("M132 134C136 141 148 141 152 134","ni|5"),("M114 154C117 157 123 157 126 154","ni|4")]
    e=[(circ(98,y,13,15),"wh"),(circ(142,y,13,15),"wh"),(circ(100,y+2,7.5,9),"ni"),(circ(140,y+2,7.5,9),"ni"),(circ(103,y-2,2.8),"wh"),(circ(143,y-2,2.8),"wh")]
    e=[(p,c+"!olho") for p,c in e]
    ck=[(circ(80,154,8,5),"mg@0.55"),(circ(160,154,8,5),"mg@0.55")]
    if mood=='shy': m=[("M112 156C116 161 124 161 128 156","ni|4.5")]
    elif mood=='happy': m=[("M106 154C110 168 130 168 134 154C126 157 114 157 106 154z","ni"),("M112 161C116 166 124 166 128 161C123 159 117 159 112 161z","mg")]
    else:
        m=[("M106 155C112 164 126 165 136 153","ni|5")]
        e+=[("M84 117L110 124","ni|5.5"),("M156 117L130 124","ni|5.5")]
    return e+ck+m
def phones(c="wh>li",pad="mg>vi",w=9):
    return [("M62 140C58 78 94 60 120 60C146 60 182 78 178 140",f"{c}|{w}"),
      ("M54 126C54 118 60 114 66 114L72 114L72 166L66 166C60 166 54 162 54 154z",pad),("M186 126C186 118 180 114 174 114L168 114L168 166L174 166C180 166 186 162 186 154z",pad),
      ("M72 118L78 122L78 158L72 162z","ni"),("M168 118L162 122L162 158L168 162z","ni")]
def bars(h,c="wh",y=196,w=6):
    n=len(h);x0=120-(n*w+(n-1)*4)/2
    return [(f"M{x0+i*(w+4):g} {y}L{x0+i*(w+4):g} {y-k}L{x0+i*(w+4)+w:g} {y-k}L{x0+i*(w+4)+w:g} {y}z",c) for i,k in enumerate(h)]
def arms(c="pu>vi",up=False):
    if up:
        a="M66 160C48 156 38 140 36 124C35 116 47 114 50 122C54 134 62 142 74 146z"
    else: a="M66 152C50 156 42 168 42 180C42 188 54 189 56 181C58 173 64 169 74 168z"
    return [(a,c),(mir(a),c)]
def cape(c="mg>wi",long=True):
    b=214 if long else 200
    return [(f"M78 98C44 128 32 172 26 {b}C46 {b-8} 54 {b-2} 70 {b-6}L170 {b-6}C186 {b-2} 194 {b-8} 214 {b}C208 172 196 128 162 98z",c),
            (f"M78 98C56 130 50 176 48 {b-5}C54 {b-3} 60 {b-3} 70 {b-6}L80 120z","ni@0.3"),(mir(f"M78 98C56 130 50 176 48 {b-5}C54 {b-3} 60 {b-3} 70 {b-6}L80 120z"),"ni@0.3")]
def flame(s=1,c1="mg>vi",c2="wh>li"):
    t=78
    f=lambda k:f"M{120-26*k:g} {t+8}C{120-34*k:g} {t-20*k:g} {120-14*k:g} {t-30*k:g} {120-12*k:g} {t-54*k:g}C{120+6*k:g} {t-46*k:g} {120+8*k:g} {t-32*k:g} {120+8*k:g} {t-26*k:g}C{120+14*k:g} {t-30*k:g} {120+15*k:g} {t-36*k:g} {120+14*k:g} {t-42*k:g}C{120+30*k:g} {t-28*k:g} {120+34*k:g} {t-10*k:g} {120+26*k:g} {t+8}z"
    return [(f(s),c1),(f(s*.5),c2)]
def shield(x,y,s=1):
    p=lambda k:f"M{x:g} {y-26*k:g}C{x+10*k:g} {y-20*k:g} {x+18*k:g} {y-19*k:g} {x+23*k:g} {y-20*k:g}C{x+25*k:g} {y+8*k:g} {x+14*k:g} {y+22*k:g} {x:g} {y+30*k:g}C{x-14*k:g} {y+22*k:g} {x-25*k:g} {y+8*k:g} {x-23*k:g} {y-20*k:g}C{x-18*k:g} {y-19*k:g} {x-10*k:g} {y-20*k:g} {x:g} {y-26*k:g}z"
    return [(p(s),"wh>li"),(p(s*.8),"in>vi")]+notes([(x-3,y+9,1.05)],"wh","")
def crown(y,k=1,big=False,c="go>gd"):
    w=34*k;h=(34 if big else 26)*k
    pts=[(120-w,y),(120-w-5*k,y-h),(120-w*.45,y-h*.45),(120,y-h*1.25),(120+w*.45,y-h*.45),(120+w+5*k,y-h),(120+w,y)]
    l=[(poly(*pts),c),(f"M{120-w:g} {y-1:g}C{120-w*.4:g} {y+7*k:g} {120+w*.4:g} {y+7*k:g} {120+w:g} {y-1:g}L{120+w:g} {y+7*k:g}C{120+w*.4:g} {y+15*k:g} {120-w*.4:g} {y+15*k:g} {120-w:g} {y+7*k:g}z","gd")]
    for (x,yy) in (pts[1],pts[3],pts[5]): l.append((circ(x,yy,4.6*k),"wh>go"))
    l+= [(circ(120,y+7*k,5*k),"mg"),(circ(120-w*.6,y+4*k,3.4*k),"wh"),(circ(120+w*.6,y+4*k,3.4*k),"wh")]
    return l
def mic(x,y,c="wh>li",r=0): # cetro
    return [(f"M{x-3.5:g} {y}L{x+3.5:g} {y}L{x+3:g} {y+74}L{x-3:g} {y+74}z","go>gd"),(circ(x,y-10,14),c),(f"M{x-12:g} {y-14}L{x+12:g} {y-14}","ni@0.45|2.5"),(f"M{x-13:g} {y-6}L{x+13:g} {y-6}","ni@0.45|2.5"),(f"M{x-9:g} {y+2}L{x+9:g} {y+2}L{x+6:g} {y+10}L{x-6:g} {y+10}z","go")]
def pads(c="wh>li"):
    p="M50 150C44 130 58 114 80 114C84 126 78 144 66 156C60 158 54 156 50 150z"
    return [(p,c),(mir(p),c),(circ(64,135,5),"mg"),(circ(176,135,5),"mg")]
def wing(k=1,c="wh>li",n=3):
    l=[]
    for i in range(n):
        t=i/ max(1,n-1); y=128+i*20*k; x=72-(64-14*i)*k; top=y-(52-20*i)*k
        l.append(f"M78 {y+10:g}C{x+34*k:g} {y+6:g} {x+4:g} {(y+top)/2+8:g} {x:g} {top:g}C{x+20*k:g} {top+22*k:g} {x+48*k:g} {y-26*k:g} 80 {y-14:g}z")
    r=[]
    for p in l: r+=[(p,c),(mir(p),c)]
    return r
def rings(rs,c="pu"): return [(circ(120,122,r),f"{c}@{o}|{w}!brilho") for r,o,w in rs]
def rays(r1,r2,n,c,w=.05):
    l=[]
    for i in range(n):
        a=2*math.pi*i/n-math.pi/2; R=r2 if i%2==0 else r2*.88
        l.append(poly(*[(round(120+q*math.cos(a+d),1),round(122+q*math.sin(a+d),1)) for q,d in ((r1,-w),(R,-w*1.3),(R,w*1.3),(r1,w))]))
    return [("".join(l),c+"!brilho")]
def shadow(w=52): return [(circ(120,216,w,8),"ni@0.35")]
def spark(l,c="wh"): return [(star(x,y,r),c+"!brilho") for x,y,r in l]

egg="M120 76C152 76 172 118 172 154C172 188 150 210 120 210C90 210 68 188 68 154C68 118 88 76 120 76z"
S=[]
S.append(("Semente Sonora",shadow(46)+[(egg,"in>ni"),("M120 210C150 210 172 188 172 154C172 148 171 142 170 136C166 172 146 194 116 196C100 197 88 192 79 184C89 201 103 210 120 210z","ni@0.4"),("M90 116C96 100 104 92 112 89C105 99 100 110 98 124C93 125 89 122 90 116z","wh@0.18"),
  ("M69 170L84 160L97 172L111 160L125 173L139 160L153 172L171 161","li@0.55|4")]+eyes('sleep')+notes([(168,84,1.0)],"li@0.7")+notes([(186,58,.7)],"li@0.45")))
def leaf(): return [("M120 80C119 70 120 62 122 54","li|5.5"),("M122 56C126 36 146 30 162 34C160 52 144 64 122 56z","mg>vi"),("M121 62C114 46 98 42 84 48C88 62 104 70 121 62z","pu>vi")]
S.append(("Broto de Ritmo",shadow(46)+feet()+leaf()+body()+eyes('shy')))
S.append(("Faísca Musical",shadow()+feet()+[(poly((126,22),(104,56),(119,56),(112,82),(140,46),(124,46),(136,22)),"wh>mg")]+arms()+body()+eyes('happy')+phones()+spark([(44,78,11),(198,66,9),(206,104,6)],"li")))
S.append(("Chama do Refrão",shadow()+feet()+arms(up=True)+body("mg>vi")+eyes('happy')+phones()+flame(.92)+notes([(30,96,1.1),(204,92,1.1)],"li")+spark([(52,60,8),(186,52,8)])))
S.append(("Guardião dos Acordes",shadow(58)+cape("in>ni",False)+feet()+arms()+body("pu>in")+eyes('bold')+phones()+flame(.75)+shield(174,176,.95)+spark([(40,74,9),(204,82,7)],"li")))
helmet=[("M66 120C62 76 92 56 120 56C148 56 178 76 174 120C160 104 142 98 120 98C98 98 80 104 66 120z","wh>li"),("M66 120C80 104 98 98 120 98C142 98 160 104 174 120L175 126C160 111 142 105 120 105C98 105 80 111 65 126z","pu"),("M116 58L124 58L126 104L114 104z","pu>vi")]
plume=[("M118 62C110 36 122 18 150 14C144 22 148 26 158 26C150 32 152 38 160 42C146 42 134 50 126 62z","mg>wi")]
sword=[("M196 60L203 74L201 150L191 150L189 74z","wh>li"),("M180 148L212 148L212 156L180 156z","go"),("M192 156L200 156L200 178L192 178z","wi"),(circ(196,181,6),"go")]
S.append(("Cavaleiro do Groove",shadow(60)+cape("mg>wi",False)+feet("li>pu")+plume+sword+arms()+body("vi>in")+eyes('bold')+helmet+[("M54 126C54 118 60 114 66 114L72 114L72 166L66 166C60 166 54 162 54 154z","mg>vi"),("M186 126C186 118 180 114 174 114L168 114L168 166L174 166C180 166 186 162 186 154z","mg>vi")]+shield(62,180,.85)+spark([(36,70,9)],"li")))
hat=[("M74 88C90 78 150 78 166 88C162 60 146 44 138 18C132 34 118 40 104 46C90 56 80 70 74 88z","in>vi"),("M62 90C82 72 158 72 178 90C182 98 176 102 166 98C144 88 96 88 74 98C64 102 58 98 62 90z","vi>in"),(star(116,64,13,.42,5),"go")]
S.append(("Mestre da Harmonia",rings([(98,.5,3),(110,.25,2)])+shadow(58)+cape("in>ni")+feet()+arms(up=True)+body("pu>vi")+eyes('happy')+hat+[("M92 176C102 184 138 184 148 176L144 200C134 206 106 206 96 200z","ni@0.4")]+bars([10,18,13,20,9],"wh",200,5)+notes([(22,96,1.25),(210,150,1.1),(204,64,1.2),(20,160,.95)],"li")+spark([(48,46,9),(186,34,7)],"mg")))
def cone(x,y,r): return [(circ(x,y,r),"li"),(circ(x,y,r*.8),"ni"),(circ(x,y,r*.5),"pu>vi"),(circ(x,y,r*.2),"wh")]
horn="M76 92C58 88 44 72 46 46C54 62 68 68 88 72z"
S.append(("Titã do Som",rings([(104,.35,5)],"mg")+rays(97,115,16,"pu@0.45",.045)+shadow(66)+[("M46 158C26 164 20 184 26 202C34 212 52 208 56 196L72 172z","vi>in"),(mir("M46 158C26 164 20 184 26 202C34 212 52 208 56 196L72 172z"),"vi>in")]+feet("li>pu")+[(horn,"wh>li"),(mir(horn),"wh>li")]+body("vi>ni")+eyes('bold')+pads()+phones("mg>vi","wh>li",11)+cone(120,188,17)+spark([(120,46,12)],"mg")))
fur=[("M76 172C92 186 148 186 164 172C170 176 170 184 164 188C146 200 94 200 76 188C70 184 70 176 76 172z","wh"),]+[(circ(x,y,2.6),"ni") for x,y in ((90,185),(108,190),(132,190),(150,185))]
S.append(("Rei das Batidas",rings([(102,.35,3)],"go")+shadow(66)+cape("mg>wi")+feet("go>gd")+arms()+body("pu>vi")+eyes('happy')+fur+phones("wh>li","mg>vi")+crown(68,1)+mic(204,120)+spark([(36,80,10),(48,46,6),(176,30,7)],"go")))
S.append(("Imperador das Ondas",rings([(88,.55,4),(101,.4,3.5),(114,.25,3)],"mg")+shadow(70)+wing(.95,"li>pu",3)+cape("in>ni")+feet("go>gd")+arms()+body("mg>vi")+eyes('bold')+fur+[(star(120,186,9,.45,5),"go")]+phones("go>gd","wh>li",10)+crown(66,1.15,True)+mic(208,118,"go>gd")+spark([(28,58,9),(212,52,9)],"wh")))
halo=[(circ(120,20,40,10),"go|6"),(circ(120,20,40,10),"wh@0.7|2")]
S.append(("Divindade da Música",rays(60,118,24,"go@0.35",.06)+rings([(112,.55,3)],"go")+shadow(74)+wing(1.02,"wh>li",4)+feet("wh>go")+arms(up=True,c="wh>pu")+body("wh>pu")+eyes('happy')+[("M88 176C100 188 140 188 152 176L148 198C134 208 106 208 92 198z","vi>in")]+bars([9,16,22,16,9],"go",202,5)+phones("go>gd","mg>vi",10)+crown(70,1,True)+halo+notes([(26,206,1.1),(200,206,1.1)],"go")+spark([(40,40,11),(200,40,11),(18,96,7),(222,96,7)],"wh")))
AT=[0,1,3,6,10,15,21,28,36,44,50]
COL={"ni":"#160A33","in":"#4B1BFF","vi":"#7A1CFF","pu":"#A24BFF","li":"#CDB0FF","mg":"#E02BFF","wi":"#8A1AA6","wh":"#FFFFFF","go":"#FFD873","gd":"#E08A2E"}
def parse(c):
    w=None;o=1;tag=''
    if '!' in c: c,tag=c.split('!')
    if '|' in c: c,w=c.split('|');w=float(w)
    if '@' in c:
        c,o=c.split('@')
        o=float(o)
    a=c.split('>')
    return a,o,w,tag
def layer(p, c):
    colors, opacity, width, tag = parse(c)
    return [p, [COL[x] for x in colors], opacity, width or 0] + ([tag] if tag else [])
if __name__ == '__main__':
    import json, os
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app', 'src', 'main', 'assets', 'personagem.json')
    with open(out, 'w', encoding='utf8') as f:
        f.write('[\n' + ',\n'.join(json.dumps({'name': name, 'at': at, 'layers': [layer(*l) for l in layers]}, ensure_ascii=False, separators=(',', ':')) for (name, layers), at in zip(S, AT)) + '\n]\n')
