"""Deterministic host audition using actual voclib and system FluidSynth/SoundFont.

Does not copy the SoundFont, private WAV, or synth library into the app.
Outputs go only to the user-specified evidence directory.
"""
import argparse, ctypes as c, ctypes.util, math, pathlib, time, json, hashlib
import numpy as np
from scipy.io import wavfile
from scipy.signal import resample_poly, butter, sosfilt
from scipy.ndimage import uniform_filter1d
p=argparse.ArgumentParser()
p.add_argument('--probe',required=True)
p.add_argument('--input',required=True)
p.add_argument('--out',required=True)
p.add_argument('--sf2',default='/usr/share/sounds/sf2/TimGM6mb.sf2')
a=p.parse_args()
out=pathlib.Path(a.out);out.mkdir(parents=True,exist_ok=True)
rate=48000; hop=480
ptr=np.ctypeslib.ndpointer(dtype=np.float32, ndim=1, flags='C_CONTIGUOUS')
lib=c.CDLL(a.probe)
lib.shubab_voclib_render.argtypes=[ptr,ptr,ptr,c.c_uint,c.c_uint,c.c_ubyte,c.c_ubyte,c.c_float,c.c_uint]
lib.shubab_voclib_render.restype=c.c_int
def fl(x):return np.ascontiguousarray(x,dtype=np.float32)
def rms(x):return float(np.sqrt(np.mean(np.square(x.astype(np.float64)))))
def wav(name,x):wavfile.write(out/name,rate,np.round(np.clip(x,-.9999,.9999)*32767).astype(np.int16))
def levelmatch(x, ref, target=None):
    gain=(rms(ref) if target is None else target)/(rms(x)+1e-12)
    gain=min(gain,.88/(np.max(np.abs(x))+1e-12))
    return fl(x*gain),float(gain)
def read(path):
    sr,x=wavfile.read(path)
    if np.issubdtype(x.dtype,np.integer):x=x.astype(np.float32)/max(abs(np.iinfo(x.dtype).min),np.iinfo(x.dtype).max)
    else:x=fl(x)
    if x.ndim>1:x=x.mean(axis=1)
    div=math.gcd(sr,rate)
    return fl(resample_poly(x,rate//div,sr//div)) if sr!=rate else fl(x)
# Equivalent difference estimator principle to YIN, with anti-aliasing resampler.
# Operates at 8 kHz (60–1000 Hz candidates), centered 36ms support; no invented F0 in silence.
def estimate(x):
    y=resample_poly(x,1,6)
    yr=8000; size=176; maxlag=int(yr/60); minlag=8
    support=size+maxlag; half=support//2
    pad=np.pad(y,(half, support))
    f=[]; confidence=[]
    for k in range(0,len(x),hop):
        i=k//6; frame=pad[i:i+support].astype(np.float64)
        frame-=frame.mean()
        energy=np.mean(frame**2)
        if energy<1.5e-5:
            f.append(0.);confidence.append(0.);continue
        d=np.array([np.dot(frame[:size]-frame[lag:lag+size],frame[:size]-frame[lag:lag+size]) for lag in range(1,maxlag+1)])
        cm=np.r_[1.,d*np.arange(1,maxlag+1)/np.maximum(np.cumsum(d),1e-12)]
        minima=[k for k in range(minlag,maxlag) if cm[k]<=cm[k-1] and cm[k]<cm[k+1]]
        candidates=[k for k in minima if cm[k]<.15]
        k=candidates[0] if candidates else min(minima,key=lambda k:cm[k],default=maxlag)
        if cm[k]>.29:
            f.append(0.);confidence.append(1-float(cm[k]));continue
        l,r=cm[k-1],cm[min(k+1,maxlag)]; den=2*(2*cm[k]-r-l)
        correction=np.clip((r-l)/den,-.5,.5) if abs(den)>1e-12 else 0
        f.append(yr/(k+correction));confidence.append(1-float(cm[k]))
    return np.array(f),np.array(confidence)
fluid=c.CDLL(ctypes.util.find_library('fluidsynth'))
def bind(name,ret,*types):
    f=getattr(fluid,name);f.restype=ret;f.argtypes=list(types);return f
V=c.c_void_p;I=c.c_int
new_settings=bind('new_fluid_settings',V)
delete_settings=bind('delete_fluid_settings',None,V)
setnum=bind('fluid_settings_setnum',I,V,c.c_char_p,c.c_double)
setint=bind('fluid_settings_setint',I,V,c.c_char_p,I)
new_synth=bind('new_fluid_synth',V,V)
destroy=bind('delete_fluid_synth',None,V)
sfload=bind('fluid_synth_sfload',I,V,c.c_char_p,I)
select=bind('fluid_synth_program_select',I,V,I,I,I,I)
sensitivity=bind('fluid_synth_pitch_wheel_sens',I,V,I,I)
bend=bind('fluid_synth_pitch_bend',I,V,I,I)
noteon=bind('fluid_synth_noteon',I,V,I,I,I)
noteoff=bind('fluid_synth_noteoff',I,V,I,I)
alloff=bind('fluid_synth_all_sounds_off',I,V,I)
write=bind('fluid_synth_write_float',I,V,I,ptr,I,I,ptr,I,I)
def carrier(f0,n,program,unvoiced=False):
    settings=new_settings()
    if not settings:raise RuntimeError('FluidSynth settings')
    setnum(settings,b'synth.sample-rate',rate);setnum(settings,b'synth.gain',.8)
    setint(settings,b'synth.reverb.active',0);setint(settings,b'synth.chorus.active',0)
    synth=new_synth(settings)
    if not synth:raise RuntimeError('FluidSynth synth allocation')
    src=np.zeros(n,np.float32);active=None;lastnote=None;start=time.perf_counter()
    try:
        sid=sfload(synth,a.sf2.encode(),1)
        if sid<0 or select(synth,0,sid,0,program)<0:raise RuntimeError('SoundFont program unavailable')
        sensitivity(synth,0,12)
        for i,f in enumerate(f0):
            pos=i*hop;length=min(hop,n-pos)
            if length<=0:break
            if f<=0:
                if active is not None:noteoff(synth,0,active);active=None
            else:
                midi=69+12*np.log2(f/440)
                if active is None or abs(midi-active)>11.7:
                    if active is not None:noteoff(synth,0,active)
                    active=int(np.clip(round(midi),0,127))
                    bend(synth,0,int(np.clip(round(8192+(midi-active)*8192/12),0,16383)))
                    noteon(synth,0,active,100)
                bend(synth,0,int(np.clip(round(8192+(midi-active)*8192/12),0,16383)))
            left=np.zeros(length,np.float32);right=np.zeros_like(left)
            if write(synth,length,left,0,1,right,0,1)!=0:raise RuntimeError('FluidSynth render')
            src[pos:pos+length]=(left+right)*.5
        if unvoiced:
            # Modulator carries the detailed envelope, noise merely excites unvoiced bands.
            mask=uniform_filter1d(np.repeat(f0<=0,hop)[:n].astype(float),size=481)
            noise=sosfilt(butter(2,[1500,7200],btype='band',fs=rate,output='sos'),np.random.default_rng(42).normal(0,.20,n))
            src=fl(src+noise*mask)
        return src,time.perf_counter()-start
    finally:destroy(synth);delete_settings(settings)
def voc(x,car,bands,filters,reaction,block=512):
    y=np.empty_like(x);start=time.perf_counter()
    assert lib.shubab_voclib_render(fl(car),fl(x),y,len(x),rate,bands,filters,reaction,block)==1
    assert np.isfinite(y).all()
    return y,time.perf_counter()-start
def metrics(x):
    return {'peak':float(np.max(np.abs(x))), 'rms':rms(x),'clipped':int(np.count_nonzero(np.abs(x)>=1)), 'nonfinite':int(np.count_nonzero(~np.isfinite(x)))}
# Known pitch, including octave jumps, vibrato, unvoiced noise, and silence.
t=np.arange(rate*5)/rate
f=np.select([t<.7,t<1.4,t<2.1,t<2.8,t<3.5],[110,220,330,165,440],0).astype(float)
f*=2**((28*np.sin(2*np.pi*5*t))/1200)
phi=2*np.pi*np.cumsum(f)/rate
x=fl((.18*np.sin(phi)+.07*np.sin(2*phi)+.045*np.sin(3*phi))*(f>0))
noise=(t>=3.5)&(t<4.3);x[noise]=np.random.default_rng(23).normal(0,.045,np.count_nonzero(noise))
est,conf=estimate(x)
at=np.arange(len(est))*hop
truth=f[at]
edge=np.min(np.abs(t[at,None]-np.array([0,.7,1.4,2.1,2.8,3.5,4.3,5.])),axis=1)>.04
voiced=(truth>0)&edge;nonvoice=(truth==0)&edge
valid=voiced&(est>0)
err=np.abs(1200*np.log2(est[valid]/truth[valid]))
pitch={'median_cents':float(np.median(err)), 'p95_cents':float(np.percentile(err,95)),
       'octave_errors':int(np.count_nonzero(err>600)), 'voiced_misses':int(np.count_nonzero(voiced&~valid)),
       'voiced_frames':int(voiced.sum()),'unvoiced_false_positive':int(np.count_nonzero(nonvoice&(est>0))),'unvoiced_frames':int(nonvoice.sum())}
car,elapsed=carrier(est,len(x),81,True)
car,_=levelmatch(car,car,.20)
syn,tm=voc(x,car,16,4,.03)
syn2,_=voc(x,car,16,4,.03,137)
silent,_=voc(np.zeros_like(x),car,16,4,.03)
assert np.max(np.abs(syn-syn2))<1e-7
assert np.max(np.abs(silent))==0
assert pitch['median_cents']<20 and pitch['octave_errors']==0 and pitch['unvoiced_false_positive']==0
wav('synthetic-input.wav',x);wav('synthetic-carrier.wav',car);wav('synthetic-voclib.wav',levelmatch(syn,x)[0])
# Private user-provided vocal snippet. Ground truth unavailable; report measured coverage only.
x=read(a.input)
f0,confidence=estimate(x)
r={'source_sha256':hashlib.sha256(pathlib.Path(a.input).read_bytes()).hexdigest(),'rate_hz':rate,'frames':len(x),'seconds':len(x)/rate,
   'synthetic_pitch':pitch,'synthetic_voclib':{**metrics(syn),'block_max_abs_diff':float(np.max(np.abs(syn-syn2))), 'silence_peak':float(np.max(np.abs(silent))), 'render_seconds':tm,'fluid_seconds':elapsed},
   'actual_pitch_voiced_fraction':float(np.mean(f0>0)), 'actual_pitch_voiced_median_hz':float(np.median(f0[f0>0])) if np.any(f0>0) else None,
   'actual_pitch_note':'No independently labeled F0; not an accuracy claim', 'renders':[]}
wav('original.wav',x)
for name,program in [('lead',81),('pad',89),('bass',38)]:
    y,sec=carrier(f0,len(x),program,True);y,gain=levelmatch(y,y,.20)
    wav(f'fluid-{name}-carrier.wav',y)
    r['renders'].append({'type':'fluid','preset':name,'gm_program_zero_based':program,'render_seconds':sec,'gain':gain,**metrics(y)})
    for bands,filters,reaction in [(11,4,.03),(16,4,.03),(24,4,.03),(32,4,.03),(24,2,.03),(24,6,.03),(24,4,.02),(24,4,.05)] if name=='lead' else [(24,4,.03)]:
        raw,sec=voc(x,y,bands,filters,reaction)
        matched,gain=levelmatch(raw,x)
        label=f'voclib-{name}-{bands}b-{filters}f-{round(1000*reaction)}ms.wav'
        wav(label,matched)
        r['renders'].append({'type':'voclib','name':label,'source_rms':rms(x),'raw_rms':rms(raw),'gain':gain,'render_seconds':sec,**metrics(matched)})
(out/'report.json').write_text(json.dumps(r,indent=2))
print(json.dumps(r,indent=2))
