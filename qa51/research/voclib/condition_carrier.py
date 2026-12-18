"""Private host experiment: balance real FluidSynth carrier level; don't alter source audio."""
import argparse, ctypes as c, pathlib, json
import numpy as np
from scipy.io import wavfile
from scipy.ndimage import uniform_filter1d
from scipy.signal import correlate, correlation_lags,resample_poly
p=argparse.ArgumentParser()
p.add_argument('--probe',required=True);p.add_argument('--dir',required=True)
a=p.parse_args();path=pathlib.Path(a.dir)
def read(n):
 r,x=wavfile.read(path/n);assert r==48000
 return np.float32(x/32768)
def rms(x):return float(np.sqrt(np.mean(np.square(x.astype('float64')))))
def env(x):return np.sqrt(np.mean(x[:len(x)//480*480].reshape(-1,480)**2,axis=1))
def stats(x,ref):
 a,b=env(x),env(ref)
 a=a-a.mean();b=b-b.mean()
 q=correlate(a,b,'full')/max(np.linalg.norm(a)*np.linalg.norm(b),1e-10)
 l=correlation_lags(len(a),len(b));m=abs(l)<=10
 i=np.flatnonzero(m)[np.argmax(q[m])]
 return {'rms':rms(x),'peak':float(max(abs(x))), 'true_peak_dbtp':float(20*np.log10(max(abs(resample_poly(x,4,1)))+1e-9)),
         'envelope_corr':float(np.corrcoef(a,b)[0,1]),'best_envelope_corr_within_100ms':float(q[i]),'lag_ms':int(l[i])*10}
ptr=np.ctypeslib.ndpointer(dtype=np.float32,ndim=1,flags='C_CONTIGUOUS')
f=c.CDLL(a.probe).shubab_voclib_render
f.argtypes=[ptr,ptr,ptr,c.c_uint,c.c_uint,c.c_ubyte,c.c_ubyte,c.c_float,c.c_uint];f.restype=c.c_int
x=read('original.wav');y=read('fluid-lead-carrier.wav')
r=[]
for ms in (0,30,60,120):
 if ms:
  power=uniform_filter1d(y*y,size=(48*ms)|1,mode='nearest')
  gain=np.clip(.18/np.sqrt(np.maximum(power,1e-5)),.25,8)
  carrier=np.float32(np.tanh(y*gain/.8)*.8)
 else:carrier=y
 for reaction in (.02,.03,.05):
  dest=np.empty_like(x)
  assert f(carrier,x,dest,len(x),48000,24,4,reaction,512)
  gain=min(rms(x)/max(rms(dest),1e-12),.86/max(abs(dest)))
  dest*=gain
  name=f'conditioned-{ms}ms-{round(reaction*1000)}ms.wav'
  wavfile.write(path/name,48000,np.round(dest*32767).astype(np.int16))
  detail={'name':name,'carrier_condition_ms':ms,'reaction_ms':round(reaction*1000),'makeup':float(gain),**stats(dest,x)}
  r.append(detail);print(detail)
(path/'conditioned.json').write_text(json.dumps(r,indent=2))
