import re,glob,sys,os
os.chdir(sys.argv[1])
nuevos=sys.argv[2:]
def limpio(t):
    out=[];i=0;n=len(t)
    while i<n:
        c=t[i]
        if t.startswith('//',i):
            j=t.find('\n',i); i=n if j<0 else j; continue
        if t.startswith('/*',i):
            j=t.find('*/',i+2); i=n if j<0 else j+2; continue
        if t.startswith('"""',i):
            j=t.find('"""',i+3); i=n if j<0 else j+3; continue
        if c=='"':
            i+=1
            while i<n and t[i]!='"': i+=2 if t[i]=='\\' else 1
            i+=1; continue
        if c=="'":
            j=i+1
            j+=2 if t[j]=='\\' else 1
            while j<n and t[j]!="'": j+=1
            i=j+1; continue
        out.append(c); i+=1
    return ''.join(out)
src={g:open(g,encoding='utf-8').read() for g in glob.glob('*.kt')}
ok=True
def aviso(t,lista):
    global ok
    print(('OK   ' if not lista else 'FALLA ')+t, lista if lista else '')
    if lista: ok=False
aviso('archivos desequilibrados',[g for g,t in src.items() if (lambda c:[c.count('{')-c.count('}'),c.count('(')-c.count(')'),c.count('[')-c.count(']')])(limpio(t))!=[0,0,0]])
validas=re.compile(r'^(package |import |class |object |interface |enum class |data class |private |internal |fun |val |var |const |abstract |open |sealed |@|/\*\*|\*|/\*| \*|//|\}|\)|$)')
aviso('líneas sueltas en columna 0',[(g,k+1) for g,t in src.items() for k,l in enumerate(re.sub(r'"""[\s\S]*?"""','""',t).split('\n')) if l and not l[0].isspace() and not validas.match(l)])
m=src['MainActivity.kt']
miembros=set()
for l in m.split('\n'):
    x=re.match(r'    (?:@Suppress\("[A-Z]+"\) )?(?:private |internal |override |lateinit |const |inner |@Volatile |protected |public )*(?:fun|val|var|class|object) (?:<[^>]+> )?(\w+)',l)
    if x: miembros.add(x.group(1))
heredados={'startActivity','startActivityForResult','finish','runOnUiThread','getSystemService','checkSelfPermission','requestPermissions','window','resources','contentResolver','packageName','intent','cacheDir','filesDir','applicationInfo','isFinishing','recreate','packageManager','applicationContext','assets','requestedOrientation','lifecycle'}
aviso('this@MainActivity.X inexistentes',[mm.group(1) for mm in re.finditer(r'this@MainActivity\.(\w+)',m) if mm.group(1) not in miembros and mm.group(1) not in heredados])
aviso('override con nombre calificado',[(g,l.strip()[:70]) for g,t in src.items() for l in t.split('\n') if 'override' in l and re.search(r'\bfun \w+\.\w+\(',l)])
def metodos_de(nombre):
    for g,t in src.items():
        mm=re.search(r'interface '+nombre+r'( : ([\w, ]+))? \{',t)
        if mm:
            ini=mm.end(); depth=1; i=ini
            while depth:
                if t[i]=='{': depth+=1
                elif t[i]=='}': depth-=1
                i+=1
            p=set(re.findall(r'^\s*fun (\w+)\(',t[ini:i-1],re.M))
            for q in [x.strip() for x in (mm.group(2) or '').split(',') if x.strip()]: p|=metodos_de(q)
            return p
    return set()
prob=[];tot=0
for g,t in src.items():
    for mm in re.finditer(r'(?:private )?val (\w+) = object : ([^{]+)\{',t):
        ini=mm.end(); depth=1; i=ini
        while depth:
            c=t[i]
            if c=='{': depth+=1
            elif c=='}': depth-=1
            i+=1
        cuerpo=t[ini:i-1]
        tipos=[x.strip() for x in re.split(r',(?![^<(]*[>)])',mm.group(2).strip())]
        req=set();deleg=set()
        for tp in tipos:
            d=re.match(r'(\w+) by (\w+)',tp); nom=d.group(1) if d else tp
            if not re.match(r'^(Anfitrion|Con)\w*$',nom): continue
            req|=metodos_de(nom)
            if d: deleg|=metodos_de(nom)
        if not req: continue
        tot+=1
        ov=set(re.findall(r'override fun (\w+)\(',cuerpo))
        f=req-ov-deleg; sb=ov-req
        if f or sb: prob.append((g,mm.group(1),sorted(f),sorted(sb)))
aviso('objetos anfitrión (%d) con métodos que faltan o sobran'%tot,prob)
pc=m.find('private val comun = object')
aviso('comun declarado antes de los que delegan',[mm.group(1) for mm in re.finditer(r'private val (\w+) = object : [^{]*by comun',m) if mm.start()<pc])
proyecto=set()
for t in src.values(): proyecto|=set(re.findall(r'\b(?:class|object|interface|enum class)\s+(\w+)',t))
stdlib={'String','Int','Long','Boolean','Pair','List','ArrayList','HashMap','Regex','Exception','Thread','Math','Unit','Set','Map','Any','Char','Array','ByteArray','StringBuilder','System','Throwable','Runnable','Float','Double','Triple','LinkedHashMap','HashSet','Collections','Charsets','Result','Comparator'}
for n in nuevos:
    t=src[n]; c=limpio(t)
    imports=set(re.findall(r'^import [\w.]+\.(\w+)$',t,re.M))
    usados=set(re.findall(r'(?<![\w.])([A-Z][A-Za-z0-9]+)(?=[.(<])',c))
    aviso(n+': clases sin resolver',sorted(u for u in usados if u not in imports and u not in proyecto and u not in stdlib and not u.isupper()))
    propios=set(re.findall(r'^    (?:private )?(?:fun|val|var) (\w+)',t,re.M))|set(re.findall(r'^class \w+\(([^)]*)\)',t,re.M) and re.findall(r'(?:private )?val (\w+):',t))
    cit=sorted(x for x in miembros if x not in propios and re.search(r'(?<![\w.])'+re.escape(x)+r'\b',c) and x not in ('Int','si'))
    print('     miembros de MainActivity citados en',n,':',cit)
print('RESULTADO:','TODO OK' if ok else 'HAY PROBLEMAS')
