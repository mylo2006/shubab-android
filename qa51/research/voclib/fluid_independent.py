"""Independent FluidSynth instrument verification. Host only, no SoundFont redistribution."""
import argparse,ctypes as c,ctypes.util,pathlib,time,json
import numpy as np
from scipy.io import wavfile
from scipy.signal import find_peaks
p=argparse.ArgumentParser()
p.add_argument('--out',required=True);p.add_argument('--sf2',default='/usr/share/sounds/sf2/TimGM6mb.sf2')
a=p.parse_args();o=pathlib.Path(a.out);o.mkdir(parents=True,exist_ok=True)
rate=48000; lib=c.CDLL(ctypes.util.find_library('fluidsynth'))
V=c.c_void_p;I=c.c_int;F=np.ctypeslib.ndpointer(dtype=np.float32,ndim=1,flags='C_CONTIGUOUS')
def fn(n,r,*t):
 x=getattr(lib,n);x.restype=r;x.argtypes=list(t);return x
settingsnew=fn('new_fluid_settings',V);settingsdel=fn('delete_fluid_settings',None,V)
sn=fn('fluid_settings_setnum',I,V,c.c_char_p,c.c_double);si=fn('fluid_settings_setint',I,V,c.c_char_p,I)
new=fn('new_fluid_synth',V,V);delete=fn('delete_fluid_synth',None,V)
load=fn('fluid_synth_sfload',I,V,c.c_char_p,I);select=fn('fluid_synth_program_select',I,V,I,I,I,I)
on=fn('fluid_synth_noteon',I,V,I,I,I);off=fn('fluid_synth_noteoff',I,V,I,I)
sens=fn('fluid_synth_pitch_wheel_sens',I,V,I,I);bend=fn('fluid_synth_pitch_bend',I,V,I,I)
write=fn('fluid_synth_write_float',I,V,I,F,I,I,F,I,I)
def rms(x):return float(np.sqrt(np.mean(x.astype('float64')**2)))
def compare_peak(x,f0):
 s=np.abs(np.fft.rfft(x*np.hanning(len(x)), n=65536)); hz=np.fft.rfftfreq(65536,1/rate)
 peaks=find_peaks(s)[0]
 cand=peaks[(hz[peaks]>f0*.94)&(hz[peaks]<f0*1.06)]
 if not len(cand):return None
 q=cand[np.argmax(s[cand])]
 return dict(expected=f0,measured=float(hz[q]),cents=float(1200*np.log2(hz[q]/f0)),relative_to_loudest=float(s[q]/(np.max(s)+1e-12)))
def test(program,name):
 s=settingsnew();sn(s,b'synth.sample-rate',rate);sn(s,b'synth.gain',.5);si(s,b'synth.reverb.active',0);si(s,b'synth.chorus.active',0)
 h=new(s); assert h
 sid=load(h,a.sf2.encode(),1);assert sid>=0 and select(h,0,sid,0,program)==0
 sens(h,0,2)
 frames=rate*10; y=np.zeros((frames,2),np.float32); events={}
 def event(t,typ,n,v=0):events.setdefault(round(t*rate),[]).append((typ,n,v))
 for t,n in ((0,57),(1.2,69),(2.4,81)):
  event(t,'on',n,90);event(t+.95,'off',n)
 for n in [57,60,64,69]:event(3.6,'on',n,80);event(4.9,'off',n)
 event(5.4,'on',57,95)
 for k in range(101):event(5.5+k*.015,'bend',round(8192+8191*k/100))
 event(7.1,'off',57);event(7.3,'bend',8192)
 times=sorted(set(events)|{frames});pos=0;t0=time.perf_counter()
 try:
  for t in times:
   n=t-pos
   while n:
    z=min(n,512);L=np.zeros(z,np.float32);R=np.zeros_like(L)
    assert write(h,z,L,0,1,R,0,1)==0
    y[pos:pos+z,0]=L;y[pos:pos+z,1]=R
    pos+=z;n-=z
   for typ,k,v in events.get(t,[]):
    if typ=='on':on(h,0,k,v)
    elif typ=='off':off(h,0,k)
    else:bend(h,0,k)
 finally:delete(h);settingsdel(s)
 assert np.isfinite(y).all() and len(y)==frames and np.max(np.abs(y))<1
 mono=y.mean(axis=1);peak=float(np.max(np.abs(y)))
 result=dict(preset=name,program_zero_based=program,frames=frames,render_seconds=time.perf_counter()-t0,peak=peak,rms=rms(y),silence_tail_rms=rms(y[rate*9:]),isolated_notes=[])
 for t,f in [(0.35,220),(1.55,440),(2.75,880)]:result['isolated_notes'].append(compare_peak(mono[int(t*rate):int((t+.25)*rate)],f))
 result['chord_fundamentals']=[compare_peak(mono[int(4.1*rate):int(4.4*rate)],440*2**((k-69)/12)) for k in [57,60,64,69]]
 result['bend_start']=compare_peak(mono[int(5.4*rate):int(5.55*rate)],220)
 result['bend_end']=compare_peak(mono[int(6.85*rate):int(7.05*rate)],220*2**(2/12))
 wavfile.write(o/(name+'-10sec.wav'),rate,np.round(y*32767).astype(np.int16))
 return result
r=[test(81,'lead'),test(89,'pad'),test(38,'bass')]
(o/'synth-report.json').write_text(json.dumps(r,indent=2));print(json.dumps(r,indent=2))
