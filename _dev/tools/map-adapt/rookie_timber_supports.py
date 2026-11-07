"""Sparse quarter-metre timber posts behind the reviewed low board fence."""
import gzip
import json
from pathlib import Path
from dress_agroprom import AIR, PLANTS, state
from dress_nii_offices import OfficePlan
from nbtlib import get, read_nbt, write_nbt

BACKUP=Path(__file__).resolve().parents[2]/'backups/rookie-timber-fences-20261103T061917Z'

def build(view):
    p=OfficePlan(view)
    p.bounds=[(-4441,-4353,69,72,3790,3844)]
    try:
        rows=json.loads(gzip.decompress((BACKUP/'block-journal.json.gz').read_bytes()))
        boards={}
        for r in rows:
            if not r['after_entity']:continue
            be=read_nbt(write_nbt('',r['after_entity']))[1]
            if get(be,'face') in (3,5):boards[tuple(r['pos'])]=get(be,'face')
        posts=[]
        for (x,y,z),face in sorted(boards.items()):
            along_x=face==3;t=x if along_x else z
            if t%6:continue
            dx,dz=(1,0) if along_x else (0,1)
            if any((x+d*dx,y,z+d*dz) not in boards for d in (-1,1)):continue
            q=(x,70,z-1) if along_x else (x-1,70,z)
            if q in view.entities:continue
            if get(view.block(q),'Name') not in AIR|PLANTS:continue
            if get(view.block((q[0],71,q[2])),'Name') not in AIR:continue
            if get(view.block((q[0],69,q[2])),'Name') not in {'minecraft:grass_block','minecraft:coarse_dirt','minecraft:gravel'}:continue
            assert get(view.block((x,70,z)),'Name')=='framedblocks:framed_collapsible_block'
            # The narrow post is in a separate cell; its two short arms extend
            # to that cell's face, exactly meeting the board at x or z == 0.
            toward='south' if along_x else 'east'
            p.edits[q]=state('spruce_fence',waterlogged='false',**{n:str(n==toward).lower() for n in ('north','south','east','west')})
            posts.append(dict(pos=q,board=[x,y,z],toward=toward,post_width=4/16,visual_post_height=1.0,collision_height=1.5,
                              arm_heights=[[6/16,9/16],[12/16,15/16]],connection='shared cell face'))
        assert 20<=len(posts)<=55,('post count',len(posts))
        p.summary=dict(sparse_posts=posts,cells=len(p.edits),spacing=6,post_width=4/16,visual_post_height=1.0,collision_height=1.5)
        p.validation=dict(grounded=True,headroom=True,board_contact='arms end on same plane as board back face',game_tested=False)
        return p
    except BaseException:p.jar.close();raise

if __name__=='__main__':
    import argparse
    from apply_rookie_village import run
    a=argparse.ArgumentParser();a.add_argument('--apply',action='store_true')
    run(a.parse_args().apply,('rookie_timber_supports',),prefix='rookie-timber-supports-')
