"""Give Granit's canteen a serving line and add local floor litter to both wings.

Offline, dry-run by default. Exact old anchors/proxies are selectively removed;
the existing locked/staged bunker writer retains the region and cell journal.
"""
import argparse
import copy
import itertools
import json
import zipfile

from add_bunker_loot import run
from dress_agroprom import AIR, HORIZONTAL, INSTANCE, packed_position, state, unpacked_position
from nbtlib import get
from rework_granit_wings import Wings
from rework_military_bunker import BACKUPS, Bunker

PREFIX = 'projecty-granit-canteen-'
PREVIOUS = BACKUPS/'projecty-granit-wings-20261027T100006Z/report.json'


class Canteen(Bunker):
    def __init__(self, view):
        super().__init__(view)
        previous=json.loads(PREVIOUS.read_text(encoding='utf-8'))
        self.rooms=previous['rooms']
        old=previous['furniture_cards']
        self.remove_cards=[c for c in old if c['group'].startswith('Столовая:')
                           and c['id']!='sfz_bingxiang']
        self.removal_cells=set()
        self.expected={}
        for c in old:
            p=tuple(c['pos'])
            assert view.block(p)==state('zcraft_decorations:'+c['id'],facing=c['facing']), ('Source furniture differs',p)
        for c in self.remove_cards:
            p=tuple(c['pos'])
            shape=self.shapes[f"{c['id']}|{HORIZONTAL[c['facing']]}|FULL"]
            for d in {unpacked_position(k) for k in shape['shapes']}|{(0,0,0)}:
                q=tuple(p[i]+d[i] for i in range(3))
                if q[1]<p[1]:continue
                b=view.block(q)
                if q!=p:
                    assert get(b,'Name')=='zcraft_decorations:collision_proxy', ('Missing old proxy',q)
                    assert get(view.entities[q],'Origin')==packed_position(p), ('Foreign proxy',q)
                self.removal_cells.add(q)
        self.native_remove={(-5459,73,2128),(-5458,73,2128),(-5457,73,2128)}
        for p in self.native_remove:assert view.block(p)==state('iron_block')
        for p in self.removal_cells|self.native_remove:
            self.expected[p]=(copy.deepcopy(view.block(p)),copy.deepcopy(view.entities.get(p)))
        removed={tuple(c['pos']) for c in self.remove_cards}
        self.cards=copy.deepcopy([c for c in old if tuple(c['pos']) not in removed])
        self.targets=[(c['role'],tuple(c['use'])) for c in self.cards if c.get('use')]
        for c in self.cards:
            self.boxes.extend((b,c['id'],tuple(c['pos'])) for b in self.visual_boxes(c['id'],c['pos'],c['facing']))
            if c['id']=='sfz_bingxiang':c['loot_category']='supply'
        # Retain and measure the north store as in the previous wing plan.
        known={tuple(c['pos']) for c in old}
        self.retained=[]
        for x,y,z in itertools.product(range(-5500,-5443),range(73,81),range(2104,2155)):
            p=(x,y,z);b=view.block(p);name=get(b,'Name')
            if p in known or not name.startswith('zcraft_decorations:') or name.endswith(':collision_proxy'):continue
            facing=get(get(b,'Properties',{}),'facing','north');name=name.split(':')[1]
            self.retained.append(dict(id=name,pos=p,facing=facing))
            self.boxes.extend((b,name,p) for b in self.visual_boxes(name,p,facing))
        # The installed implementation explicitly supports kitchen storage even
        # when an old Forge config predates those default entries.
        with zipfile.ZipFile(INSTANCE/'mods/examplemod-1.0.1.jar') as jar:
            implementation=jar.read('com/example/examplemod/decor/RaidCrateLoot.class')
            for marker in ('ALWAYS_LOOT_CRATES','zcraft_decorations:sfz_shipingui',
                           'zcraft_decorations:sfz_daxingshipingui','zcraft_decorations:sfz_bingxiang'):
                assert marker.encode() in implementation, ('Installed loot support missing',marker)
        self.loot_allow={'sfz_shipingui','sfz_daxingshipingui','sfz_bingxiang'}
        self.original_anchors=[dict(pos=tuple(c['pos'])) for c in old]

    def put(self,p,block,entity=None):
        x,y,z=p
        assert ((-5464<=x<=-5448 and 73<=y<=76 and 2128<=z<=2146)
                or (-5495<=x<=-5482 and y==73 and 2123<=z<=2133)), ('Outside dressing scope',p)
        old=self.view.block(p);be=self.view.entities.get(p)
        if old==block and be==entity:
            self.edits.pop(p,None);self.bes.pop(p,None);return
        if get(old,'Name') not in AIR or be:
            assert p in self.expected and (old,be)==self.expected[p], ('Unexpected occupied cell',p)
        self.edits[p]=block
        self.bes.pop(p,None)
        if entity:self.bes[p]=entity

    item=Wings.item
    validate=Wings.validate

    def build(self):
        for p in self.expected:self.put(p,state('air'))
        # Back-of-house: a washing station at the end of the wall, the stove
        # inside the staff area, and closed pantry storage beside cold storage.
        self.item('shui_chi',(-5464,73,2128),'east',role='Мытьё посуды в отдельном рабочем углу',
                  group='Столовая: мойка',use=(-5462.5,73,2128.5),wall=(0,-5464,'min'))
        self.targets.append(('Кухонный стол подготовки',(-5461.5,73,2130)))
        self.item('chu_fang_2',(-5459,73,2129),'south',role='Приготовление за линией раздачи',
                  group='Столовая: кухня за прилавком',use=(-5458.5,73,2131.2),tolerance=.02)
        for x in (-5457,-5449):
            self.item('sfz_daxingshipingui',(x,73,2128),'south',role='Закрытый запас продуктов у кухни',
                      group='Столовая: продуктовые шкафы',use=(x+.5,73,2130.5),
                      wall=(2,2128,'min'),category='supply')
        self.item('sfz_shipingui',(-5464,73,2131),'east',role='Запас кухни в нижнем шкафу',
                  group='Столовая: продуктовые шкафы',use=(-5462.5,73,2131),
                  wall=(0,-5464,'min'),category='supply')
        # A clear staff/customer boundary. The west end retains over two metres
        # beside storage; a two-metre customer aisle precedes the first tables.
        display_cells={-5459,-5458,-5455,-5454}
        for x in range(-5461,-5449):
            if x not in display_cells:self.block(x,73,2132,'iron_block')
            self.block(x,76,2132,'smooth_stone_slab',type='bottom',waterlogged='false')
        for x in (-5461,-5450):
            for y in (74,75):self.block(x,y,2132,'iron_block')
        for x in (-5459,-5455):
            self.item('sfz_shipingui',(x,73,2132),'south',role='Получить продукты со стороны обеденного зала',
                      group='Столовая: прилавок раздачи',use=(x+.5,73,2134),category='supply')
        self.sign((-5461,75,2133),'south',['РАЗДАЧА','Получение пищи','Кухня за прилавком','ГРАНИТ'])
        for i,(x,z) in enumerate(itertools.product((-5459,-5453),(2136,2140,2144))):
            self.item('can_zhuo_'+str(i%4+1),(x,73,z),'south',role='Обеденная группа с отдельным подходом',
                      group='Столовая: обеденная группа '+str(i+1),use=(x-1,73,z+.5))
        # Return dirty dishes near the exit, away from food issue and cooking.
        for z in (2136,2137):self.block(-5464,73,z,'iron_block')
        self.targets.append(('Возврат посуды',(-5462.5,73,2137)))
        self.block(-5464,74,2137,'heavy_weighted_pressure_plate',power='0')
        self.item('sfz_lajitong',(-5464,73,2139),'south',role='Отходы у возврата посуды, у стены',
                  group='Столовая: возврат посуды',use=(-5462.5,73,2139.5),wall=(0,-5464,'min'))
        litter=[
            ('sfz_laji_4',(-5464,73,2138),'north','Обёртки возле возврата посуды','Столовая: возврат посуды'),
            ('sfz_dishangguantou_1',(-5463,73,2140),'north','Пустая банка у мусорки','Столовая: возврат посуды'),
            ('sfz_lajidai',(-5463,73,2138),'south','Собранные отходы рядом с корзиной','Столовая: возврат посуды'),
            ('sfz_wenjian_33',(-5460,73,2131),'south','Упавшая кухонная ведомость','Столовая: кухня за прилавком'),
            ('sfz_laji_4',(-5457,73,2137),'east','Обёртки рядом с обеденным столом','Столовая: обеденные следы'),
            ('sfz_dishangguantou_1',(-5451,73,2142),'south','Пустая банка возле сидений','Столовая: обеденные следы'),
            ('sfz_laji_5',(-5449,73,2145),'north','Сметённый мусор у стены за столами','Столовая: обеденные следы'),
            ('sfz_wenjian_35',(-5456,73,2144),'south','Бумажная обёртка у последнего стола','Столовая: обеденные следы'),
            ('sfz_laji_4',(-5493,73,2132),'south','Упаковка возле оружейного резерва','Оружейная: распаковка'),
            ('sfz_wenjian_33',(-5492,73,2127),'south','Бумаги у стола осмотра','Оружейная: осмотр'),
            ('sfz_laji_4',(-5482,73,2129),'north','Обрывки упаковки у выдачи боеприпасов','Оружейная: выдача'),
            ('sfz_wenjian_33',(-5491,73,2123),'south','Лист учёта у прохода к складу','Оружейная: учёт'),
            ('sfz_dishangsanluodemuban',(-5494,73,2133),'east','Планки упаковки у транспортных ящиков','Оружейная: распаковка'),
        ]
        for name,p,facing,role,group in litter:self.item(name,p,facing,role=role,group=group)
        self.validate()
        self.features.update(removed_wooden_crates=6,floor_litter=len(litter),serving_displays=2,
                             new_food_storage=5,total_food_storage=7,moved_dining_groups=6,
                             runtime_kitchen_loot_verified=True)
        return self


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply,plan_factory=Canteen,backup_prefix=PREFIX)
