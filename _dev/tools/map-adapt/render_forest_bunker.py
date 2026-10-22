"""Render a construction-review schematic from an applied forest bunker receipt.

This intentionally retained plan is not an in-game screenshot or visual test.
"""
import argparse
import gzip
import json
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont


def render(backup, output):
    layout=json.loads((backup/'layout.json').read_text(encoding='utf-8'))
    journal=json.loads(gzip.decompress((backup/'block-journal.json.gz').read_bytes()))
    im=Image.new('RGB',(1200,1100),'#171d24')
    d=ImageDraw.Draw(im)
    def font(n,bold=False):
        return ImageFont.truetype('C:/Windows/Fonts/'+('arialbd.ttf' if bold else 'arial.ttf'),n)
    def text(x,y,s,n=18,color='#dce5ee',bold=False):
        d.text((x,y),s,font=font(n,bold),fill=color,spacing=8)
    scale=18
    def p(x,z):return 40+(x+5229)*scale,180+(z-2387)*scale
    def rect(x0,z0,x1,z1,fill,outline=None,width=1):
        d.rectangle((*p(x0,z0),*p(x1,z1)),fill=fill,outline=outline,width=width)
    text(40,30,'ЛЕСНОЙ БУНКЕР Б-12',32,bold=True)
    text(40,80,'Вход: X −5212 · Y 72 · Z 2390     |     Помещения: Y 57',20)
    text(40,118,'Схема по записанным блокам и габаритам моделей. Север сверху. Это не игровой рендер.',17,'#9baabc')
    colors={'spine':'#343d48','quarters':'#344e47','radio':'#344b60','power_store':'#51483b','mess_medical':'#49435c'}
    for name,room in layout['rooms'].items():
        x0,_,z0,x1,_,z1=room['bounds']
        rect(x0,z0,x1+1,z1+1,colors[name])
    # Follow the actual authored cells, including the internal service partition.
    for cell in journal:
        x,y,z=cell['pos']
        if y!=57:continue
        n=cell['after']['Name'][1]
        if n in ('minecraft:stone_bricks','minecraft:gray_terracotta'):
            rect(x,z,x+1,z+1,'#8c9499')
        elif n=='minecraft:iron_block':rect(x,z,x+1,z+1,'#a6b2b9','#d0dce4')
    rect(-5214,2390,-5209,2393,'#879196','#c6cdd1')
    rect(-5213,2390,-5210,2392,'#4a5358')
    for z in range(2393,2408):
        rect(-5214,z,-5209,z+1,'#8c9499')
        rect(-5213,z,-5210,z+1,'#505c66','#96a2aa')
        a,b=p(-5213,z+.5),p(-5210,z+.5)
        d.line([a,b],fill='#9fa8ad',width=1)
    rect(-5213,2408,-5210,2410,'#343d48')
    for a in layout['furniture']:
        b=a['visible_bounds']
        color=('#b9cfae' if 'chuang' in a['id'] else '#ddba77' if a['tabletop'] else '#a4b8bf')
        rect(b[0],b[2],b[3],b[5],color,'#17232b')
    rect(-5198,2412,-5197,2413,'#e9bd73','#fff0c5',2)
    x,y=p(-5212.5,2393.5)
    d.line([(x,y),(x,p(-5212.5,2406)[1])],fill='#edbd72',width=3)
    y=p(-5212.5,2406)[1]
    d.polygon([(x,y+8),(x-6,y-4),(x+6,y-4)],fill='#edbd72')
    for label,x,z in [('ЖИЛОЙ ОТСЕК',-5227,2415),('ПОСТ СВЯЗИ',-5208,2417),
                      ('ДИЗЕЛЬ',-5227.6,2426),('СКЛАД',-5221.7,2424),('БЫТОВОЙ ОТСЕК',-5208,2425)]:
        xx,yy=p(x,z);text(xx,yy,label,13,bold=True)
    xx,yy=p(-5214,2388);text(xx-180,yy,'ВХОД В СКЛОН →',17,'#edbd72',True)
    xx,yy=p(-5214,2401);text(xx-185,yy,'Лестница 72 → 57',17,'#c3ccd6')
    lx=705
    entries=[('01  Жилой отсек','Четыре двухъярусные койки.\nЛичные шкафы напротив,\nсвободный проход между рядами.'),
             ('02  Пост связи','Два места операторов, приёмник,\nтерминал и шкафы с журналами.\nЗа постом — аварийная лестница.'),
             ('03  Техника и снабжение','Дизель, инструмент и топливо\nотделены перегородкой от склада.\nНад дизельной — вентиляция.'),
             ('04  Бытовой отсек','Обеденный стол, холодильник,\nкухонная поверхность и отдельный\nстол первой помощи.')]
    yy=200
    for title,body in entries:
        text(lx,yy,title,21,'#edbd72',True)
        text(lx,yy+37,body,18)
        yy+=160
    text(lx,860,'Проверено по данным',20,bold=True)
    text(lx,898,'27 предметов · 23 подхода\nОпоры, стены и стыки ступеней\nРезервная копия и журнал сохранены',17,'#b0bfce')
    text(40,1054,'В игре: оценить вид, пройти оба выхода, проверить двери, мебель и пересчёт освещения.',17,'#aebccc')
    im.save(output)


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('backup',type=Path)
    p.add_argument('output',type=Path)
    a=p.parse_args()
    render(a.backup,a.output)
