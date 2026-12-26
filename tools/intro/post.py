import numpy as np,cv2
def grade(b):
    h,w=b.shape[:2]; br=np.minimum(np.maximum(b-1.0,0),12)
    s=cv2.resize(br,(w//4,h//4),interpolation=cv2.INTER_AREA)
    g=sum(cv2.GaussianBlur(s,(0,0),x)*k for x,k in((2.5,.30),(9,.22),(28,.16)))
    st=cv2.GaussianBlur(s,(0,0),sigmaX=w/4*.13,sigmaY=.8)*.34
    b=b+cv2.resize(g+st,(w,h))
    b=b*1.25; b=(b*(2.51*b+.03))/(b*(2.43*b+.59)+.14)
    return (np.clip(b,0,1)**(1/2.2)*255+.5).astype(np.uint8)
def load(p,w,h): return np.fromfile(p,np.float32).reshape(h,w,3)
