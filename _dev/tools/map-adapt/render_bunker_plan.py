"""Draw a reviewable floor plan from the applied bunker's construction receipt.

This is a schematic of measured footprints, not a Minecraft screenshot.
"""
from pathlib import Path
import argparse
import json
from PIL import Image, ImageDraw, ImageFont

def render(receipt, output):
    report=json.loads(receipt.read_text(encoding='utf-8'))
    im=Image.new('RGB',(1230,1320),'#171c22')
    d=ImageDraw.Draw(im)
    def font(size,bold=False):
        return ImageFont.truetype('C:/Windows/Fonts/'+('arialbd.ttf' if bold else 'arial.ttf'),size)
    def text(x,y,s,size=18,fill='#d9e1e9',bold=False):
        d.text((x,y),s,font=font(size,bold),fill=fill)
    scale=11
    def p(x,z):return (75+(x+5500)*scale,195+(z-2064)*scale)
    def rect(bounds,fill,outline=None,width=1):
        x0,y0,z0,x1,y1,z1=bounds
        d.rectangle((*p(x0,z0),*p(x1,z1)),fill=fill,outline=outline,width=width)
    text(52,36,'ПОДЗЕМНЫЙ КОМПЛЕКС «ГРАНИТ»',32,bold=True)
    text(52,85,'Рабочий мир smooth · вход X −5474, Y 73, Z 2155',20)
    text(52,117,'Схема размещения по данным сохранения. Север — сверху. Это не игровой рендер.',17,fill='#97a6b6')
    loot_count=sum('loot_category' in a for a in report['furniture_cards'])
    if loot_count:
        text(52,150,f'+{loot_count} контейнеров для обыска · отмечены янтарным контуром',17,fill='#f2c47e')
    colors={'garage':'#464a3a','radio':'#354b61','quarters':'#37564c','power':'#60453e'}
    # Original central hall and ramp, with the untouched upper storage level.
    rect((-5480,66,2066,-5467,80,2156),'#555b62','#aab2bc',2)
    rect((-5495,73,2105,-5481,79,2132),'#333640','#7e7580',2)
    x,y=p(-5494,2111)
    text(x,y,'Исходный',15);text(x,y+20,'склад',15);text(x,y+43,'этаж Y 73',14,fill='#b8a6ba')
    # Existing side entrance from the upper ramp, indicated schematically.
    d.line([p(-5481,2123),p(-5478,2123)],fill='#b8a6ba',width=4)
    for name,room in report['rooms'].items():
        bounds=room['bounds'];x0,y0,z0,x1,y1,z1=bounds
        rect((x0,y0,z0,x1+1,y1,z1+1),colors[name],'#a8b0ba',2)
    # Door cuts, matching authored openings (cell ranges inclusive).
    for x0,x1,z0,z1 in [(-5469,-5466,2099,2104),(-5469,-5466,2109,2111),
                         (-5481,-5479,2088,2090),(-5460,-5458,2079,2082)]:
        rect((x0,67,z0,x1+1,70,z1+1),'#656b70')
    # Native work surfaces: exact cells in the construction script.
    for bounds in [(-5465,67,2082,-5460,68,2083),(-5465,67,2108,-5459,68,2109),
                   (-5457,67,2117,-5454,68,2118),(-5464,67,2114,-5461,68,2116),
                   (-5490,67,2087,-5487,68,2088),(-5464,67,2077,-5461,68,2078)]:
        rect(bounds,'#99a1a5','#d1d9de')
    if report.get('features',{}).get('fuel_drums'):
        for bounds in [(-5456,67,2077,-5453,68,2078),(-5464,67,2078,-5461,68,2079)]:
            rect(bounds,'#99a1a5','#d1d9de')
    # Visible extents come from installed model elements, including rotations.
    for a in report['furniture_cards']:
        b=a['visible_bounds']
        color=('#c5d5b2' if 'chuang' in a['id'] else '#bdaa88' if 'gui' in a['id']
               else '#e7c276' if a['tabletop'] else '#99adb5')
        d.rectangle((*p(b[0],b[2]),*p(b[3],b[5])),fill=color,
                    outline='#f2c47e' if 'loot_category' in a else '#22272d',width=2 if 'loot_category' in a else 1)
    for t in report['trucks']:
        x,z=t['center_x'],t['tail_z']
        rect((x-1,67,z,x+2,71,z+5),'#798465' if t['covered'] else '#a39b76','#dde4c9')
        rect((x-1,67,z+5,x+2,71,z+8),'#7d9095','#d3dfe1')
        rect((x-1,67,z+8,x+2,70,z+10),'#798465','#d3dfe1')
        for v in (1,3,8):
            for dx in (-1.5,1.5):
                rect((x+dx,67,z+v,x+dx+.5,68,z+v+1),'#171c22')
    for name,x,z in [('ГАРАЖ',-5465,2103),('СВЯЗЬ',-5465,2117),('СМЕНА',-5493,2092),('ДИЗЕЛЬ',-5459,2072)]:
        x,y=p(x,z);text(x,y,name,16,bold=True)
    for z in range(2116,2134,3):d.line([p(-5478,z),p(-5470,z)],fill='#9ca3ab',width=2)
    x,y=p(-5477,2137);text(x,y,'РАМПА',15,bold=True)
    x,y=p(-5477,2140);text(x,y,'Y 67 → 73',13)
    d.line([p(-5474,2153),p(-5474,2145)],fill='#f2c47e',width=4)
    ax,ay=p(-5474,2145);d.polygon([(ax,ay),(ax-7,ay+13),(ax+7,ay+13)],fill='#f2c47e')
    x,y=p(-5478,2157);text(x,y,'ВХОД',16,bold=True)
    # Right-hand readable story and review notes.
    lx=790
    text(lx,204,'ЧЕТЫРЕ НОВЫХ ПОМЕЩЕНИЯ',20,bold=True)
    entries=[('01  Ремонтный гараж','Два статичных грузовика в стиле УРАЛ.\nОдин под тентом, второй с грузом.\nИнструменты, масло и наряд на ремонт.'),
             ('02  Узел связи','Два оператора, архив и стол инструктажа.\nВ журнале: 03:17 — связь прервалась.\nПриказ на выезд остался неотправленным.'),
             ('03  Дежурная смена','Четыре двухъярусные койки.\nЛичные шкафы, собранный рюкзак,\nобщий стол и прерванная перекличка.'),
             ('04  Дизельная','Два генератора и щит с выгоревшим\nконтактом. Резерв остановлен.\nНа табличке — запрет включения.')]
    if report.get('features',{}).get('fuel_drums'):
        entries[-1]=('04  Дизельная и топливный пост',
                     '8 бочек, 8 канистр и пост перелива.\nЗапас топлива, выдача полных канистр,\nвозврат пустой тары и инструмент.')
    yy=258
    for title,body in entries:
        text(lx,yy,title,20,fill='#f2c47e',bold=True)
        text(lx,yy+36,body,17)
        yy+=164
    text(lx,950,'ПРОВЕРЕНО ПО ДАННЫМ',19,bold=True)
    text(lx,989,f'• опоры и габариты {len(report["furniture_cards"])} предметов\n• подходы: призма 0,8 × 1,9 м\n• слой камня над новыми потолками\n• исходный склад и рампа сохранены',17)
    text(lx,1115,'В ИГРЕ НУЖНО ПРОВЕРИТЬ',19,bold=True)
    text(lx,1152,'Освещение, вид техники и мебели,\nпроходы, контакт со стенами и полом.\nБаза новых персонажей ждёт приёмки.',17,fill='#b7c3d0')
    text(52,1270,'Снаружи: сухие водоотводы и осыпи по краям портала. Изменения — только в saves/projecty-world.',17,fill='#97a6b6')
    output.parent.mkdir(parents=True,exist_ok=True)
    im.save(output)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('receipt',type=Path)
    parser.add_argument('--output',type=Path,default=Path(__file__).with_name('MILITARY_BUNKER_PLAN.png'))
    args=parser.parse_args()
    render(args.receipt,args.output)
