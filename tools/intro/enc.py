import subprocess,numpy as np,cv2
from post import *
from PIL import Image,ImageDraw,ImageFont
W,H,N=1024,600,112
f=ImageFont.truetype('/usr/share/fonts/truetype/google-fonts/Poppins-Bold.ttf',46)
def title(k,sp):
    im=Image.new('L',(W,H),0);d=ImageDraw.Draw(im);t='MALIBU DRIVE';w=[d.textlength(c,font=f) for c in t];x=(W-sum(w)-sp*(len(t)-1))/2
    for c,a in zip(t,w): d.text((x,44),c,font=f,fill=255);x+=a+sp
    return np.asarray(im,np.float32)[...,None]/255*k
p=subprocess.Popen('ffmpeg -y -v error -f rawvideo -pix_fmt bgr24 -s 1024x600 -r 30 -i - -vf format=yuv420p -c:v libx264 -profile:v main -level 3.1 -preset slow -crf 19 -g 30 -movflags +faststart -an intro_new.mp4'.split(),stdin=subprocess.PIPE)
pick=[]
for i in range(N):
    g=grade(load('fr/%04d.raw'%i,W,H)).astype(np.float32); t=i/30
    a=min(1,max(0,(t-2.55)/.45)); a=a*a*(3-2*a)
    if a: m=title(a,14+10*(1-a)); g=g*(1-m)+255*m
    g*=min(1,(i+1)/8)
    o=np.clip(g+.5,0,255).astype(np.uint8); p.stdin.write(o.tobytes())
    if i in(4,16,30,44,58,68,80,100): pick.append(cv2.resize(o,(768,450),interpolation=cv2.INTER_AREA))
p.stdin.close(); assert p.wait()==0
cv2.imwrite('s.jpg',np.vstack([np.hstack(pick[k:k+2]) for k in range(0,8,2)]))
