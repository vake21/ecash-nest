import cv2,numpy as np,sys
from scipy.ndimage import gaussian_filter as gf
N=1536
def hexs(*h): return np.array([[int(x[i:i+2],16) for i in(0,2,4)] for x in h],float)
def ramp(v,cols,pos):
    return np.stack([np.interp(v,pos,cols[:,k]) for k in range(3)],-1)
def scene(ref,poly,x0,x1,wl,horizon,seed,moon,trees,eye=None,reeds=()):
    rng=np.random.default_rng(seed)
    im=cv2.cvtColor(cv2.imread(ref),cv2.COLOR_BGR2RGB); im=cv2.resize(im,(1000,round(1000*im.shape[0]/im.shape[1])),interpolation=cv2.INTER_AREA)
    k=N/(x1-x0); H=horizon*N
    M=np.float32([[k,0,-x0*k],[0,k,H-wl*k]])
    g=cv2.warpAffine(cv2.imread(ref)[:,:,::-1].astype(np.float32),M@np.float32([[1000/cv2.imread(ref).shape[1],0,0],[0,1000/cv2.imread(ref).shape[1],0],[0,0,1]]),(N,N),flags=cv2.INTER_AREA,borderMode=cv2.BORDER_REPLICATE)
    m=np.zeros((N,N),np.uint8); cv2.fillPoly(m,[np.int32([[ (x-x0)*k,(y-wl)*k+H] for x,y in poly])],255)
    Y,X=np.mgrid[0:N,0:N].astype(float)
    mask=(m>0)&(Y<H+10*np.sin(X/75)+5*np.sin(X/23))
    # sky flow: vortices on a gentle drift
    vx=np.ones((N,N))*.55+.25*np.sin(Y/170); vy=.28*np.sin(X/210+1)
    vort=[(moon[0]*N,moon[1]*N,moon[2]*N*1.9,1.6)]+[(a*N,b*N,c*N,d) for a,b,c,d in moon[3]]
    swirl=np.zeros((N,N))
    for cx,cy,r,s in vort:
        dx,dy=X-cx,Y-cy; d=np.hypot(dx,dy)+1; w=np.exp(-(d/r)**2)*s*2.2
        vx=vx-dy/d*w; vy=vy+dx/d*w; swirl+=np.exp(-(d/r)**2)*np.sin(d/N*115)
    ang=np.arctan2(vy,vx)
    # sky colour
    noise=gf(rng.normal(size=(N,N)),34); noise/=noise.std()
    v=.20+.17*(Y/H)+.09*noise+.17*swirl
    sky=ramp(np.clip(v,0,1),hexs("040d10","08201f","103a36","245a4c","6f9d68","c3bd72"),[0,.2,.42,.62,.82,1])
    d=np.hypot(X-moon[0]*N,Y-moon[1]*N)/(moon[2]*N)
    halo=np.clip(np.exp(-((d-.6)/1.0)**2)*(.75+.25*np.cos(d*9)),0,1)*(d<3.2)
    sky=sky*(1-halo[...,None]*.85)+hexs("d9c65f")[0]*halo[...,None]*.85
    core=1/(1+np.exp((d-.62)*22)); sky=sky*(1-core[...,None])+hexs("fbeeb0")[0]*core[...,None]
    for a,b,c,_ in moon[3]:
        dd=np.hypot(X-a*N,Y-b*N)/(c*N*.30); hh=np.exp(-dd**2); sky=sky*(1-hh[...,None])+hexs("efe29a")[0]*hh[...,None]
    img=sky.copy(); lab=np.zeros((N,N),int)
    # far tree line, with cypress trunks
    tl=H-N*(.045+.025*np.sin(X/130)+.02*np.sin(X/47+2)); t=(Y>tl)&(Y<H)
    for tx,tw,th in trees:
        bx=(X/N-tx)*N+10*np.sin(Y/70+tx*9); hw=tw*N*(.35+.65*np.clip((Y/N-horizon+th)/th,0,1)**2)
        t|=(abs(bx)<hw)&(Y>H-th*N)&(Y<H)
        for q in range(6):
            cx=tx*N+rng.normal()*tw*N*1.6; cy=H-th*N+rng.uniform(-.02,.16)*N
            t|=((X-cx)/(tw*N*2.2))**2+((Y-cy)/(.045*N))**2<1
    tcol=ramp(np.clip(.4+.18*noise,0,1),hexs("04100c","0c2419","1b4029"),[0,.5,1]); img[t]=tcol[t]; lab[t]=1
    ang=np.where(t,np.pi/2+.35*noise,ang)
    for rx,rh,bend in reeds:
        fy=np.clip((H-Y)/(rh*N),0,1); cx=rx*N+bend*N*fy**2; on=(Y<H)&(Y>H-rh*N)
        r=on&(abs(X-cx)<5.5-2*fy); img[r]=hexs("2d5a36")[0]+noise[r][:,None]*14; lab[r]=4; ang=np.where(r,-np.pi/2+bend*2,ang)
        r=on&(abs(X-cx)<15)&(fy>.74)&(fy<.95); img[r]=hexs("4a2a12")[0]+np.clip((cx-X)[r],-12,12)[:,None]*-2.6; lab[r]=4; ang=np.where(r,-np.pi/2+bend*2,ang)
    # water
    w=Y>=H; dep=np.clip((Y-H)/(N-H),0,1)
    wv=.34-.2*dep+.16*np.sin(Y/13+3*np.sin(X/190)+noise)*(.6+.4*noise.clip(-1,1))
    water=ramp(np.clip(wv,0,1),hexs("05120e","0b2a23","17503f","3b7f5f","86ab74"),[0,.25,.5,.75,1])
    mr=np.exp(-((X-moon[0]*N)/(N*(.05+.07*dep)))**2)*(.5+.5*np.sin(Y/11+2*np.sin(X/60)))*(1-.5*dep)
    water=water*(1-mr[...,None]*.85)+hexs("e5d47c")[0]*mr[...,None]*.85
    # reflection of the head
    ry=np.clip(2*H-Y+14*np.sin(Y/18),0,N-1).astype(np.float32); refm=cv2.remap(mask.astype(np.float32),X.astype(np.float32),ry,cv2.INTER_LINEAR)*np.clip(1-dep*1.5,0,1)
    img[w]=water[w]; img=np.where((w)[...,None],img*(1-.72*refm[...,None])+hexs("0a1c12")[0]*.72*refm[...,None],img); lab[w]=2
    ang=np.where(w,.16*np.sin(X/95+Y/33),ang)
    # gator: tone from the photo, colour from the palette
    L=cv2.cvtColor(g.clip(0,255).astype(np.uint8),cv2.COLOR_RGB2LAB)[...,0]/255.
    cl=cv2.createCLAHE(2.0,(6,6)).apply((L*255).astype(np.uint8))/255.
    L=.55*L+.45*cl; lo,hi=np.percentile(L[mask],[2,98.5]); L=np.clip((L-lo)/(hi-lo),0,1)**.78
    gat=ramp(L,hexs("040c0a","0b221d","17402f","2f6440","6a8a48","bdb868","f6eec2"),[0,.14,.32,.52,.72,.88,1])
    warm=(g[...,0]-g[...,2])/255.; warm=np.clip((gf(warm,3)-.13)/.2,0,1)[...,None]; gat=gat*(1-.6*warm)+ramp(L,hexs("2a1a0c","a8742c","f4dfa0"),[0,.5,1])*.6*warm
    img[mask]=gat[mask]; lab[mask]=3
    from scipy.ndimage import distance_transform_edt as edt
    di=edt(mask); c=np.clip(1-di/9,0,1)*(Y<H-25)*mask; img=img*(1-.8*c[...,None])+hexs("06110d")[0]*.8*c[...,None]
    do=edt(~mask); c=np.clip(1-do/10,0,1)*(Y<H-8)*(~mask); img=img*(1-.75*c[...,None])+hexs("050d0b")[0]*.75*c[...,None]
    ripp=np.exp(-(do/26)**2)*w*(~mask)*(.5+.5*np.sin(do/5)); img=img*(1-.6*ripp[...,None])+hexs("7fa56f")[0]*.6*ripp[...,None]
    if eye:
        ex,ey,er=(eye[0]-x0)*k,(eye[1]-wl)*k+H,eye[2]*k
        q=np.hypot((X-ex)/1.12,Y-ey)/er; a=1/(1+np.exp((q-1)*14))*mask/(1+np.exp(np.clip(-((Y-ey)/er+.52+.18*(X-ex)/er)*14,-50,50)))
        iris=ramp(np.clip((Y-ey)/er*.5+.5,0,1),hexs("4a2a0c","b5781f","e6bf5c"),[0,.55,1]); img=img*(1-a[...,None])+iris*a[...,None]
        pu=(1/(1+np.exp(np.minimum(50,1)*0+np.minimum(60,(np.hypot((X-ex)/.26,Y-ey)/er-.80)*12))))[...,None]; img=img*(1-pu)+hexs("050805")[0]*pu
        gl=np.exp(-(np.hypot(X-ex+er*.42,Y-ey+er*.38)/(er*.2))**2)[...,None]; img=img*(1-gl)+hexs("fffbe0")[0]*gl
        rim=np.exp(-((q-1.12)/.16)**2)[...,None]*mask[...,None]; img=img*(1-.8*rim)+hexs("050c08")[0]*.8*rim
    Ls=gf(L,5); gx=cv2.Sobel(Ls,cv2.CV_64F,1,0); gy=cv2.Sobel(Ls,cv2.CV_64F,0,1)
    J=[gf(a,12) for a in(gx*gx,gy*gy,gx*gy)]; ga=.5*np.arctan2(2*J[2],J[0]-J[1])+np.pi/2
    ang=np.where(mask,ga,ang)
    return img,ang,lab
def paint(img,ang,lab,seed,out,E=None):
    rng=np.random.default_rng(seed+1)
    can=np.zeros((N,N,3),np.float32)+hexs("1a2f22")[0].astype(np.float32); hgt=np.zeros((N,N),np.float32)
    cs,sn=np.cos(ang),np.sin(ang)
    def layer(w,step,ln,region,density=1.,detail=None,jit=10):
        ref=np.stack([gf(img[...,k],w*.28) for k in range(3)],-1)
        pts=[(x+rng.uniform(-.6,.6)*step,y+rng.uniform(-.6,.6)*step) for y in np.arange(0,N,step) for x in np.arange(0,N,step)]
        rng.shuffle(pts)
        for x,y in pts:
            xi,yi=int(np.clip(x,0,N-1)),int(np.clip(y,0,N-1))
            l=lab[yi,xi]
            if l not in region or rng.random()>density: continue
            if detail is not None and detail[yi,xi]<rng.random()*.5: continue
            c=ref[yi,xi]; path=[(x,y)]; n=max(3,int(ln*rng.uniform(.6,1.3)/6)); px,py=x,y; ox,oy=None,None
            for _ in range(n):
                a,b=int(np.clip(px,0,N-1)),int(np.clip(py,0,N-1)); ux,uy=cs[b,a],sn[b,a]
                if ox is not None and ux*ox+uy*oy<0: ux,uy=-ux,-uy
                px+=ux*6;py+=uy*6;ox,oy=ux,uy
                a,b=int(np.clip(px,0,N-1)),int(np.clip(py,0,N-1))
                if lab[b,a]!=l or np.abs(ref[b,a]-c).sum()>95: break
                path.append((px,py))
            if len(path)<3: path=[(x-cs[yi,xi]*w*.5,y-sn[yi,xi]*w*.5),(x,y),(x+cs[yi,xi]*w*.5,y+sn[yi,xi]*w*.5)]
            p=np.array(path); t=np.gradient(p,axis=0); nrm=np.stack([-t[:,1],t[:,0]],1); nrm/=np.linalg.norm(nrm,axis=1,keepdims=True)+1e-6
            lum=rng.normal()*jit; col=c+lum+rng.normal(size=3)*jit*.55; nb=max(3,int(w/2.6)); taper=np.sin(np.linspace(.35,np.pi-.25,len(p)))**.5
            for q in np.linspace(-1,1,nb):
                pp=p+nrm*(q*w*.5*taper)[:,None]; bc=np.clip(col+rng.normal()*jit*.8,0,255); th=max(1,int(round(w/nb*1.35)))
                ip=[np.int32(pp*8)]
                cv2.polylines(can,ip,False,[float(v) for v in bc],th,cv2.LINE_AA,3)
                cv2.polylines(hgt,ip,False,float(.35+.5*(abs(q)**2)+rng.uniform(0,.5)+w*.006),th,cv2.LINE_AA,3)
    grad=np.zeros((N,N))
    G=gf(img.mean(-1),2); grad=np.hypot(cv2.Sobel(G,cv2.CV_64F,1,0),cv2.Sobel(G,cv2.CV_64F,0,1)); grad=np.clip(gf(grad,4)/np.percentile(grad,92),0,1)
    from scipy.ndimage import binary_erosion as be
    gm=lab==3; cont=(gf((gm^np.roll(gm,6,0)|gm^np.roll(gm,6,1)).astype(float),5)>.12)*1.; cont[lab==2]=0
    eyem=np.zeros((N,N)); 
    if E: yy,xx=np.mgrid[0:N,0:N]; eyem[np.hypot(xx-E[0],yy-E[1])<E[2]*1.45]=1
    layer(46,24,150,{0,1,2,3}); layer(26,17,120,{0,1,2},.9,jit=13)
    layer(20,9,60,{4},1,jit=8); layer(9,5,30,{4},1,jit=9); layer(18,11,60,{3},1,jit=8); layer(10,7,34,{3},.9,grad+.15,jit=8); layer(6,4.5,20,{3},.95,grad,jit=6)
    layer(14,15,90,{0,2},.42,jit=16); layer(7,4,46,{3,0},1,cont,jit=5); layer(5,3,9,{3},1,eyem,jit=3)
    h=gf(hgt,1.1); gx=cv2.Sobel(h,cv2.CV_32F,1,0,ksize=3);gy=cv2.Sobel(h,cv2.CV_32F,0,1,ksize=3)
    sh=np.clip(1+(-gx*.6-gy*.8)*.085*-1,.72,1.32)[...,None]
    o=np.clip(can*sh,0,255)
    g=o.mean(-1,keepdims=True); o=np.clip(g+(o-g)*1.12,0,255).astype(np.uint8)
    cv2.imwrite(out+"-full.png",o[:,:,::-1])
    m=np.zeros((N,N),np.uint8); r=int(N*.205); p=int(N*.04); cv2.rectangle(m,(p+r,p),(N-p-r,N-p),255,-1); cv2.rectangle(m,(p,p+r),(N-p,N-p-r),255,-1)
    for a in(p+r,N-p-r):
        for b in(p+r,N-p-r): cv2.circle(m,(a,b),r,255,-1)
    m=gf(m.astype(float),1.2); cv2.imwrite(out+"-icon.png",cv2.resize(np.dstack([o[:,:,::-1],m.astype(np.uint8)]),(1024,1024),interpolation=cv2.INTER_AREA))
if __name__=="__main__":
    nps=[(40,600),(60,400),(72,365),(90,325),(130,300),(190,298),(240,296),(330,280),(430,245),(447,200),(465,178),(500,163),(540,180),(600,178),(700,190),(760,205),(820,222),(900,232),(1000,250),(1000,600)]
    nasa=[(95,460),(93,400),(100,372),(130,348),(175,350),(200,360),(320,345),(355,328),(378,290),(410,270),(445,263),(470,277),(540,264),(600,272),(640,258),(665,268),(715,243),(745,268),(790,255),(825,275),(905,268),(1000,270),(1000,600),(95,600)]
    J=[("D","ref-nps.jpg",nps,-12,948,470,.735,5,(.27,.195,.08,[(.60,.12,.085,1.2),(.88,.20,.07,-1.0)]),[],(612,240,25),[(.075,.40,-.015),(.135,.29,.02),(.035,.27,-.02),(.945,.60,.02),(.905,.50,-.015)]),
       ("E","ref-nasa.jpg",nasa,20,760,452,.70,9,(.70,.20,.085,[(.36,.15,.10,1.3),(.92,.34,.06,1.)]),[],(403,304,15),[(.05,.46,-.01),(.11,.36,.02),(.02,.30,-.01)])]
    for n,ref,poly,x0,x1,wl,hz,sd,moon,trees,eye,reeds in J:
        if len(sys.argv)>1 and n not in sys.argv[1]: continue
        k=N/(x1-x0); i,a,l=scene(ref,poly,x0,x1,wl,hz,sd,moon,trees,eye,reeds); paint(i,a,l,sd,n,((eye[0]-x0)*k,(eye[1]-wl)*k+hz*N,eye[2]*k))
