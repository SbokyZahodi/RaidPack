"""Fetch public CC0 field-recording previews, recording provenance and byte hashes.

No login, token or restricted original download is used. Freesound serves the
same high-quality previews through its public player. Originals stay untouched.
"""
from pathlib import Path
import concurrent.futures
import hashlib
import html
import json
import re
import urllib.request

FOLDER=Path(__file__).resolve().parent/'sources-recorded'
SOURCES=[
    ('thegreatbelow','548340','helicopter_hover'),
    ('lorefold','607310','geared_motor'),
    ('GeorgeHopkins','448975','fabric_flag'),
    ('SamsterBirdies','587442','metal_drop'),
    ('jessepash','139970','power_breaker'),
    ('V0iDin6','829850','circuit_breaker'),
    ('IENBA','648959','damped_thud'),
]

def fetch(item):
    author,identifier,name=item
    page=f'https://freesound.org/people/{author}/sounds/{identifier}/'
    request=urllib.request.Request(page,headers={'User-Agent':'Mozilla/5.0'})
    text=urllib.request.urlopen(request,timeout=40).read().decode()
    assert 'creativecommons.org/publicdomain/zero' in text,(identifier,'CC0 not confirmed')
    url=re.search(r'https://cdn.freesound.org/previews/\d+/\d+_\d+-hq.mp3',text).group(0)
    title=html.unescape(re.search(r'<title>(.*?)</title>',text,re.S).group(1)).strip()
    path=FOLDER/(name+'.mp3')
    if not path.exists(): path.write_bytes(urllib.request.urlopen(url,timeout=40).read())
    data=path.read_bytes()
    print(path.name,len(data))
    return {'file':path.name,'author':author,'id':identifier,'title':title,'url':page,'download':url,
            'license':'CC0-1.0','sha256':hashlib.sha256(data).hexdigest(),'bytes':len(data),
            'note':'Unmodified public high-quality preview. Original full-resolution download requires login.'}

if __name__=='__main__':
    FOLDER.mkdir(parents=True,exist_ok=True)
    with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool: results=list(pool.map(fetch,SOURCES))
    (FOLDER/'sources.json').write_text(json.dumps(results,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
