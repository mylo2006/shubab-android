from pathlib import Path
import argparse
cli=argparse.ArgumentParser()
cli.add_argument('--input',required=True);cli.add_argument('--render-dir',required=True);cli.add_argument('--out',required=True)
args=cli.parse_args()
out=Path(args.out);out.mkdir(parents=True,exist_ok=True)
from scipy.io import wavfile
from scipy.signal import lfilter,resample_poly
import numpy as np,json
r,x=wavfile.read(args.input);x=x.astype(float)/32768
names=['robot','soft','hard','three-slots']
ys=[wavfile.read(Path(args.render_dir)/(n+'.wav'))[1].astype(float)/32768 for n in names]
def filt(x,ms):
 a=1-np.exp(-1/(r*ms*.001));return lfilter([a],[1,-(1-a)],x)
def env(x):return np.sqrt(np.mean(x[:len(x)//160*160].reshape(-1,160)**2,axis=1))
def corr(a,b):return float(np.corrcoef(a,b)[0,1])
def score(y): 
 a=env(x);b=env(y);n=len(a)//2
 return corr(a[:n],b[:n]),corr(a[n:],b[n:]),rms(y),float(max(abs(y)))
def rms(v):return float(np.sqrt(np.mean(v*v)))
def process(y,envms,gainms,ratio,limit):
 d=filt(x*x,envms);w=filt(y*y,envms)
 dgate=np.clip((np.sqrt(d)-.0015)/.008,0,1)
 target=np.clip(ratio*np.sqrt(d/(w+1e-7)),.12,limit)*dgate
 gain=filt(target,gainms)
 return y*gain
before=[score(y) for y in ys]
all=[]
for em in [6,10,16,24,35]:
 for gm in [5,10,20,35]:
  for ratio in [.65,.75,.85]:
   for limit in [1.6,2.2]:
    after=[score(process(y,em,gm,ratio,limit)) for y in ys]
    if any(a[3]>.89 or a[2]<b[2]*.7 for a,b in zip(after,before)):continue
    all.append((float(np.mean([a[0]-b[0] for a,b in zip(after,before)])),em,gm,ratio,limit,after))
all.sort(reverse=True,key=lambda v:v[0])
best=all[0];print('best',best[:5])
res={'train_settings':best[1:5],'baseline':[],'candidate':[]}
for n,b,a,y in zip(names,before,best[-1],ys):
 print(n,'before',b,'after',a)
 res['baseline'].append(dict(name=n,train=b[0],holdout=b[1],rms=b[2],peak=b[3]))
 res['candidate'].append(dict(name=n,train=a[0],holdout=a[1],rms=a[2],peak=a[3]))
 z=process(y,*best[1:5]);wavfile.write(out/(n+'-guard-pilot.wav'),r,np.round(z*32767).astype(np.int16))
(out/'envelope-guard-offline-pilot.json').write_text(json.dumps(res,indent=2))
