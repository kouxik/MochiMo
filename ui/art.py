"""Draw the original twilight skyline and mochi mascot."""
import random, cairosvg
random.seed(7)
s='''<svg width="1200" height="620" xmlns="http://www.w3.org/2000/svg"><defs>
<linearGradient id="sky" x2="0" y2="1"><stop stop-color="#6659c6"/><stop offset=".46" stop-color="#c393e6"/><stop offset=".78" stop-color="#ffacba"/><stop offset="1" stop-color="#ffdcad"/></linearGradient>
<linearGradient id="shade"><stop stop-color="#221940" stop-opacity=".82"/><stop offset=".7" stop-color="#36205d" stop-opacity="0"/></linearGradient>
<linearGradient id="fur" x2=".3" y2="1"><stop stop-color="#fffef8"/><stop offset=".66" stop-color="#fff6ee"/><stop offset="1" stop-color="#e4b6ef"/></linearGradient>
<radialGradient id="halo"><stop stop-color="#fff5c6"/><stop offset="1" stop-color="#fff5c6" stop-opacity="0"/></radialGradient>
</defs>'''
def path(d,c,stroke='none',w=0):
 global s
 s+=f'<path d="{d}" fill="{c}" stroke="{stroke}" stroke-linecap="round" stroke-linejoin="round" stroke-width="{w}"/>'
def oval(x,y,w,h,c):
 global s
 s+=f'<ellipse cx="{x}" cy="{y}" rx="{w}" ry="{h}" fill="{c}"/>'
def rect(x,y,w,h,c):
 global s
 s+=f'<rect x="{x}" y="{y}" width="{w}" height="{h}" fill="{c}"/>'
def star(x,y,r,c):
 path(f'M{x} {y-r}q1 {r} {r*.74} {r}q{-r*.74} 1 {-r*.74} {r}q-1 {-r} {-r*.74} {-r}q{r*.74} -1 {r*.74} {-r}',c)
rect(0,0,1200,620,'url(#sky)')
oval(845,173,231,231,'url(#halo)')
oval(845,173,91,91,'#fff6d1')
for i in range(96):
 x,y=random.randrange(1200),random.randrange(370)
 star(x,y,random.choice([2,3,4,5,10,16]),'#fff2db')
for x,y in [(510,121),(680,85),(1050,81)]:
 path(f'M{x} {y}l139 -57 -131 57Z','#ffe0e8')
for x,y,k in [(421,316,1),(1080,261,.85),(910,226,.36),(660,362,.45),(737,209,.32),(40,228,1.3)]:
 s+=f'<g transform="translate({x} {y}) scale({k})">'
 path('M-249 0Q-190 -9 -150 -7Q-125 -37 -86 -28Q-67 -91 -11 -80C14 -168 132 -155 146 -55Q191 -70 223 -24L372 -11L255 0Z','#ffd4d6')
 path('M-212 1L-99 -12Q-54 -63 -16 -48Q0 -111 54 -109Q97 -115 123 -36Q187 -40 207 -15L341 -7Z','#ecafe1')
 path('M-107 19L130 8L219 16Z','#ffd7da')
 s+='</g>'
path('M0 495L340 363L430 421L619 370L761 426L876 401L977 439L1200 339V620H0Z','#ab7ec4')
for layer,c in enumerate(['#9066af','#604a91','#3b326b']):
 x=0
 while x<1200:
  w=random.randrange(35,89)
  y=random.randrange(409,530)+41*layer
  rect(x,y,w,240,c);rect(x+6,y-13,20,15,c)
  for a in range(x+6,x+w-8,14):
   for b in range(y+9,610,19):
    if random.random()<.32:rect(a,b,7,9,random.choice(['#eda1ce','#ffe2a8']))
  x+=w+3
ink='#332552'
for i in [0,35,51]:
 path(f'M-50 {74+i}Q350 {442+i} 635 {276+i}Q861 {145+i} 1223 {57+i}','none',ink,4)
path('M637 630L625 220M570 258L691 251M569 301L696 297','none',ink,14)
for x in [580,606,657,680]:rect(x,231,10,25,ink)
path('M0 611L1200 516V620H0Z','#241e44')
path('M0 606L1200 511V528L0 622Z','#8062ab')
rect(0,0,1200,620,'url(#shade)')
bg=s
def cat():
 global s
 path('M1009 469C1164 506 1095 383 1150 394C1223 417 1141 571 1014 507Z','url(#fur)',ink,10)
 path('M834 338Q835 211 862 223L931 275Q970 265 1001 274L1063 213Q1094 200 1091 326C1181 445 1109 541 990 541L905 550C768 560 725 441 834 338Z','url(#fur)',ink,11)
 path('M855 308L858 252L899 285Z M1028 282L1065 242L1071 305Z','#ffa2bd')
 for x,y in [(872,383),(991,375)]:
  oval(x,y,13,20,ink);oval(x-3,y-7,4,6,'white')
  oval(x+(24 if x>900 else -24),y+34,23,12,'#ff9eb3')
 path('M913 405q10 14 19 -2q9 14 19 -2','none',ink,7)
 path('M808 377l-35 -9M803 401l-35 5M1061 360l38 -13M1066 385l38 2','none',ink,6)
 path('M1058 463Q1120 434 1199 450L1172 478L1194 499Q1114 475 1052 501Z','#ff638d',ink,9)
 path('M789 457Q941 510 1117 432Q1135 452 1114 475Q953 554 794 498Z','#ff779f',ink,9)
 path('M824 539Q825 488 876 523M1001 528Q1037 481 1060 526','#fff0ef',ink,9)
 star(1039,327,28,'#ffbc4c')
cat()
for x,y in [(754,349),(1129,287),(726,465),(1150,177)]:star(x,y,23,'#fff6bd')
def save(name):cairosvg.svg2png(bytestring=(s+'</svg>').encode(),write_to='res/drawable-nodpi/'+name+'.png')
save('sky')
for dark,day in [('#6659c6','#85caff'),('#c393e6','#ffd5ef'),('#ffacba','#ffdaac'),('#221940','#fff5f2'),('#36205d','#ffefe8'),('#ecafe1','#ffc5e1'),('#ffd4d6','#fffafa'),('#332552','#4e3568')]:
 s=s.replace(dark,day)
save('day')
s=bg[:bg.index('<rect')].replace('width="1200" height="620"','width="512" height="512" viewBox="676 115 540 540"')
rect(676,115,540,540,'#8d78ff')
cat()
save('mochi')
s=bg[:bg.index('<rect')].replace('width="1200" height="620"','width="512" height="448" viewBox="746 179 462 404"')
cat()
save('mascot')
