# Writes awkward ZIP files byte by byte. python3 mkzips.py <outdir>. Standard library only.
import struct, zlib, sys, os, io
def crc(b): return zlib.crc32(b)&0xffffffff
def deflate(b):
    c=zlib.compressobj(9,zlib.DEFLATED,-15); return c.compress(b)+c.flush()
def png(w,h,shade):
    raw=b''.join(b'\0'+bytes([(shade+(x*y)%40)%256 for x in range(w)]) for y in range(h))
    def ch(t,d): return struct.pack('>I',len(d))+t+d+struct.pack('>I',crc(t+d))
    return b'\x89PNG\r\n\x1a\n'+ch(b'IHDR',struct.pack('>IIBBBBB',w,h,8,0,0,0,0))+ch(b'IDAT',zlib.compress(raw))+ch(b'IEND',b'')
class Zip:
    def __init__(s): s.b=io.BytesIO(); s.cd=[]
    def add(s,name,data,method=0,flags=0,extra=b'',desc=False,mark=b'PK\7\x08',zip64=False,lie=None,raw=None,note=b'',gone=False):
        off=s.b.tell(); comp=raw if raw is not None else (deflate(data) if method==8 else data)
        c,cs,us=crc(data),len(comp),len(data)
        lie=lie or {}; c,cs,us=lie.get('crc',c),lie.get('csize',cs),lie.get('usize',us)
        if desc: flags|=8
        lc,lcs,lus=(0,0,0) if desc else (c,cs,us)
        le=ce=extra
        if zip64:
            le=struct.pack('<HHQQ',1,16,lus,lcs)+le; ce=struct.pack('<HHQQQ',1,24,us,cs,off)+ce; lcs=lus=0xffffffff
        s.b.write(struct.pack('<IHHHHHIIIHH',0x04034b50,45 if zip64 else 20,flags,method,0,0x5921,lc,lcs,lus,len(name),len(le))+name+le+comp)
        if desc: s.b.write(mark+struct.pack('<III',c,cs,us))
        if gone: return # deleted: still in the file, but not on the list
        f=0xffffffff
        s.cd.append(struct.pack('<IHHHHHHIIIHHHHHII',0x02014b50,20,45 if zip64 else 20,flags,method,0,0x5921,c,f if zip64 else cs,f if zip64 else us,len(name),len(ce),len(note),0,0,0,lie.get('place',f if zip64 else off))+name+ce+note)
    def done(s,comment=b'',zip64=False,between=b'',more=b'',place=None,over=0):
        off=s.b.tell() if place is None else place; cd=b''.join(s.cd); s.b.write(cd+between); n=len(s.cd)+over
        if zip64:
            e=s.b.tell(); s.b.write(struct.pack('<IQHHIIQQQQ',0x06064b50,44+len(more),45,45,0,0,n,n,len(cd),off)+more); s.b.write(struct.pack('<IIQI',0x07064b50,0,e,1))
            s.b.write(struct.pack('<IHHHHIIH',0x06054b50,0,0,0xffff,0xffff,0xffffffff,0xffffffff,len(comment))+comment)
        else: s.b.write(struct.pack('<IHHHHIIH',0x06054b50,0,0,n,n,len(cd),off,len(comment))+comment)
        return s.b.getvalue()
P=[png(8+i,12,100+i*20) for i in range(6)]
def simple(names,gone=(),done={},**k):
    z=Zip()
    for i,n in enumerate(names): z.add(n,P[i%6],method=8 if i%2 else 0,gone=n in gone,**k)
    return z.done(**done)
def make():
    o={}
    o['plain.cbz']=simple([b'1.png',b'2.png',b'10.png'])
    o['sjis.cbz']=simple(['第1話/表紙.png'.encode('cp932'),'第1話/上.png'.encode('cp932'),'第1話/下.png'.encode('cp932'),'第1話/002.png'.encode('cp932')])
    o['sjis_digits.cbz']=simple(['漫画 第2話.png'.encode('cp932'),'漫画 第10話.png'.encode('cp932'),'漫画 第1話.png'.encode('cp932')])
    # Read as Shift-JIS, an à and the letter after it are one sign for Apple, and nothing for Windows.
    o['cp437.cbz']=simple(['café 1.png'.encode('cp437'),'café 2.png'.encode('cp437'),'pàgina 1.png'.encode('cp437')])
    o['utf8_flag.cbz']=simple(['表紙.png'.encode(),'002.png'.encode()],flags=0x800)
    o['utf8_noflag.cbz']=simple(['表紙.png'.encode(),'002.png'.encode()])
    # Swift takes these two for the same text.
    o['accents.cbz']=simple(['é.png'.encode(),'e\u0301.png'.encode()])
    z=Zip()
    for n,real,of in [(b'?3?/001.png','第3話/001.png',b'?3?/001.png'),(b'002.png','renamed since.png',b'old.png')]:
        real=real.encode(); z.add(n,P[0],extra=struct.pack('<HHBI',0x7075,5+len(real),1,crc(of))+real)
    o['unicode_extra.cbz']=z.done()
    # A Windows that isn't Japanese writes a question mark for every sign it doesn't have.
    z=Zip()
    for i,real in enumerate(['上/001.png','下/001.png']):
        n=real.encode('cp437','replace'); real=real.encode(); z.add(n,P[i],extra=struct.pack('<HHBI',0x7075,5+len(real),1,crc(n))+real)
    o['same_old_names.cbz']=z.done()
    z=Zip()
    for i in range(3): z.add(b'%03d.png'%i,P[i],method=8,desc=True)
    o['descriptors.cbz']=z.done()
    z=Zip()
    for i in range(3): z.add(b'%03d.png'%i,P[i],method=8 if i else 0,zip64=True)
    z.add(b'far.png',P[4],extra=struct.pack('<HHQ',1,8,(1<<64)-1),lie={'place':0xffffffff}) # no number reaches that far
    z.add(b'gone.png',P[3],gone=True); o['zip64.cbz']=z.done(zip64=True); o['zip64_prefix.cbz']=b'MZ'+b'\x90'*500+o['zip64.cbz']
    # The place of the list is no number that fits, and only the last 16 bits of the count are right. Of the second file only the place is written long.
    z=Zip(); z.add(b'1.png',P[0],zip64=True); z.add(b'2.png',P[1],extra=struct.pack('<HHQ',1,8,z.b.tell()),lie={'place':0xffffffff})
    z.add(b'gone.png',P[3],gone=True); o['zip64_odd.cbz']=z.done(zip64=True,place=1<<63,more=b'\0'*9,over=1<<16)
    z=Zip(); z.add(b'001.png',P[0]); z.add(b'002.png',P[1],flags=1,raw=b'\x55'*12+P[1]); z.add(b'003.png',P[2],method=8); z.add(b'004.png',P[3],flags=0x2000); o['one_encrypted.cbz']=z.done()
    z=Zip(); z.add(b'001.png',P[0]); z.add(b'002.png',P[1],method=14,raw=b'\x09\x14\x05\x00'+b'\x11'*40); z.add(b'003.png',P[2],method=8); o['one_lzma.cbz']=z.done()
    z=Zip()
    for n,d in [(b'Book/',b''),(b'Book/001.png',P[0]),(b'Book/002.png',P[1]),(b'Book/.DS_Store',b'\0\0\0\1Bud1'),(b'Book/Thumbs.db',b'\xd0\xcf'),(b'__MACOSX/Book/._001.png',b'\0\5\x16\7'+b'\0'*30),(b'Book/ComicInfo.xml',b'<?xml version="1.0"?><ComicInfo><Title>T</Title></ComicInfo>'),(b'Book/credits.txt',b'hi')]: z.add(n,d,method=8 if d else 0)
    o['junk.cbz']=z.done()
    z=Zip(); z.add(b'../../evil.png',P[0]); z.add(b'/abs/2.png',P[1]); z.add(b'ch1\\003.png',P[2]); o['paths.cbz']=z.done()
    z=Zip(); z.add(b'001.png',P[0]); z.add(b'001.png',P[1]); z.add(b'002.png',P[2]); o['duplicates.cbz']=z.done()
    full=simple([b'%03d.png'%i for i in range(6)]); cut=full.index(b'PK\1\2'); o['no_directory.cbz']=full[:cut-20]
    d=Zip()
    for i in range(5): d.add(b'%03d.png'%i,P[i],method=8,desc=True)
    f2=d.done(); o['no_directory_descriptors.cbz']=f2[:f2.index(b'PK\1\2')-5]
    # Only what follows most of these says how long they are. The first has a false end in it. After the second and the last there is no mark,
    # and after the third a wrong one. The fourth has other files in it. It says its length itself, and what follows it is wrong.
    z=Zip(); z.add(b'1.png',P[0]+b'PK\7\x08'+b'.'*20,desc=True); z.add(b'2.png',P[1],desc=True,mark=b''); z.add(b'3.png',P[2],method=8,desc=True,mark=b'PK\7\7')
    b=o['plain.cbz']; b=b[:b.index(b'PK\1\2')]; z.add(b'4.cbz',b,flags=8,raw=b+b'PK\7\x08'+b'\0'*12,lie={'csize':len(b)}); z.add(b'5.png',P[4],desc=True,mark=b'')
    end=z.b.tell(); o['odd_descriptors.cbz']=z.done()[:end+50]
    # No list, and by chance the first page has the marks of a file and of a list in it.
    z=Zip(); z.add(b'1.png',P[0]+b'PK\3\4PK\1\2'+b'.'*40,desc=True); z.add(b'2.png',P[1],desc=True); o['chance_marks.cbz']=z.b.getvalue()
    # No list either. In front of the first page only its checksum is missing, and behind the second the sizes are written long.
    z=Zip(); d=P[0]; n=len(d); z.add(b'1.png',d,flags=8,raw=d+b'PK\7\x08'+struct.pack('<III',crc(d),n,n),lie={'crc':0,'csize':n})
    d=P[1]; n=len(d); z.add(b'2.png',d,flags=8,raw=d+b'PK\7\x08'+struct.pack('<IQQ',crc(d),n,n),lie={'crc':0,'csize':0,'usize':0}); o['checksum_behind.cbz']=z.b.getvalue()
    # The last file breaks off, and something in it looks like the start of another one.
    z=Zip(); z.add(b'1.png',P[0]); z.add(b'2.png',P[1],method=8,desc=True,raw=b'\0'+struct.pack('<HH',200,0xffff-200)+P[1][:60]+b'PK\3\4'+b'.'*40)
    b=z.done(); o['cut_short.cbz']=b[:b.index(b'PK\7\x08')]
    # The search for files reads 64 KB at a time, and the mark of the first one lies across two such pieces.
    b=simple([b'1.png',b'2.png']); o['late_start.cbz']=b'\0'*65534+b[:b.index(b'PK\1\2')]
    o['half_directory.cbz']=full[:cut+80]
    third=full.index(b'PK\1\2',full.index(b'PK\1\2',cut+1)+1); o['torn_directory.cbz']=full[:third]+b'\0'*9+full[third+9:]
    # Its end says that the list is empty.
    b=simple([b'1.png',b'2.png']); o['says_empty.cbz']=b[:-14]+b'\0'*8+b[-6:]
    # A deleted file is found by its header, but not on the list. It shows up as soon as the list isn't read.
    names=dict(names=[b'1.png',b'2.png',b'gone.png'],gone=[b'gone.png'])
    o['prefix.cbz']=b'MZ'+b'\x90'*500+simple(**names)
    o['comment_trap.cbz']=simple(**names,done=dict(comment=(b'PK\5\6'+b'\0'*18+b'tail').rjust(0xffff,b'x')))
    o['trailing_junk.cbz']=simple(**names)+b'\0'*300
    o['between.cbz']=simple(**names,done=dict(between=b'\0'*30))
    o['notes.cbz']=simple(**names,note=b'scanned at home')
    z=Zip(); z.add(b'1.png',P[0]); z.add(b'2.png',P[1],method=8,lie={'crc':0x12345678}); z.add(b'3.png',P[2]); o['bad_crc.cbz']=z.done()
    z=Zip(); z.add(b'1.png',P[0]); z.add(b'2.png',P[1],method=8,raw=b'\0'+struct.pack('<HH',100,0xffff-100)+P[1][:100]+b'\7'); o['torn_page.cbz']=z.done()
    z=Zip(); z.add(b'1.png',P[0],zip64=True,lie={'csize':(1<<64)-1}); b=z.done(); o['endless.cbz']=b[:b.index(b'PK\1\2')]
    big=b'\0'*(40<<20); z=Zip(); z.add(b'1.png',P[0]); z.add(b'2.png',big,method=8); o['bomb_40mb.cbz']=z.done()
    z=Zip(); z.add(b'1.png',P[0]); z.add(b'2.png',big[:4<<20],method=8,lie={'usize':1000}); o['bomb_lying_size.cbz']=z.done()
    z=Zip(); z.add(b'1.png',P[0]); z.add(b'2.png',b'\0'*(97<<20),method=8); o['bomb_97mb.cbz']=z.done()
    z=Zip(); z.add(b'1.png',P[0]); z.add(b'2.png',P[1],lie={'csize':0x7fffff00,'usize':0x7fffff00}); o['past_end.cbz']=z.done()
    # Two places on the list are wrong. At one there is no file, and the other is too close to the end.
    z=Zip(); z.add(b'1.png',P[0]); z.add(b'2.png',P[1],lie={'place':7}); z.add(b'3.png',P[2],lie={'place':740}); o['lost.cbz']=z.done()
    o['empty.cbz']=Zip().done(); o['zero_bytes.cbz']=b''
    o['really_pdf.cbz']=b'%PDF-1.7\n'+b'\x44'*200
    o['really_rar.cbz']=b'Rar!\x1a\x07\x01\x00'+b'\x33'*200; o['really_7z.cbz']=b"7z\xbc\xaf'\x1c\0\4"+b'\x22'*200
    o['no_extension.cbz']=simple([b'page one',b'page two'])
    o['nul_name.cbz']=simple([b'001\0.png',b'002.png'])
    whole=simple([b'%d.png'%i for i in (1,2,3,4)]); k=whole.index(P[2])+60
    o['piece_missing.cbz']=whole[:k]+whole[k+40:]; o['piece_doubled.cbz']=whole[:k+40]+whole[k:]
    return o
if __name__=='__main__':
    out=sys.argv[1]; os.makedirs(out,exist_ok=True)
    for n,b in make().items(): open(os.path.join(out,n),'wb').write(b)
    print(len(os.listdir(out)),'files')
