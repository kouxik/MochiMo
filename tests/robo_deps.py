from concurrent.futures import ThreadPoolExecutor
import subprocess as sp,xml.etree.ElementTree as et,os
def grab(url,f):
 if not os.path.isfile(f):sp.run(['curl','--max-time','110','--retry','1','-fsSL',url,'-o',f],check=True)
def fetch(k):
 g,a,v,t=k
 url=('https://dl.google.com/dl/android/maven2/' if g.startswith('androidx') else 'https://repo.maven.apache.org/maven2/')+g.replace('.','/')+'/'+a+'/'+v+'/'+a+'-'+v
 if g=="org.robolectric" and a=="junit":a="robo-junit"
 try:
  grab(url+'.'+t,a+'.'+t)
  if t=='aar':
   sp.run(['unzip','-p',a+'.aar','classes.jar'],stdout=open(a+'.jar','wb'));return []
  if not g.startswith('org.robolectric'):return []
  grab(url+'.pom',a+'.pom')
  out=[]
  for e in et.parse(a+'.pom').findall('./{*}dependencies/{*}dependency'):
   f=lambda x,d='':e.findtext('{*}'+x,d)
   if f('scope')!='test':out.append((f('groupId'),f('artifactId'),f('version'),f('type','jar')))
  return out
 except Exception as e:raise RuntimeError(k) from e
jobs=[('org.robolectric','robolectric','4.14.1','jar'),('junit','junit','4.13.2','jar'),('org.hamcrest','hamcrest-core','1.3','jar'),('com.google.guava','failureaccess','1.0.2','jar'),('org.ow2.asm','asm-tree','9.7.1','jar'),('org.ow2.asm','asm-analysis','9.7.1','jar')]
done=set()
with ThreadPoolExecutor(10) as pool:
 while jobs:
  done.update(jobs);jobs=set(k for ls in pool.map(fetch,jobs) for k in ls)-done

ver='15-robolectric-12650502-i7'
jar='android-all-instrumented-'+ver+'.jar'
grab('https://repo.maven.apache.org/maven2/org/robolectric/android-all-instrumented/'+ver+'/'+jar,jar)
