"""Close the unintended half-block gap beneath the white cottage's grey flue.

The four authored roof collapses are explicitly retained.
"""
from dress_agroprom import state
from dress_nii_offices import OfficePlan
from nbtlib import get

def build(view):
    p=OfficePlan(view)
    q=(-4390,74,3806)
    old=view.block(q);be=view.entities.get(q)
    assert get(old,'Name')=='framedblocks:framed_collapsible_block'
    assert be and get(be,'face')==1 and get(be,'offsets')==279048,('roof profile changed',be)
    assert get(get(get(be,'camo'),'state'),'Name')=='minecraft:red_wool'
    for y in (73,75,76,77,78):
        assert get(view.block((q[0],y,q[2])),'Name')=='minecraft:chiseled_quartz_block',('flue changed',y)
    p.bounds=[(-4390,-4390,74,74,3806,3806)]
    p.edits[q]=state('chiseled_quartz_block')
    p.summary=dict(location='white cottage grey chimney',cells=1,authored_roof_collapses_retained=4,
                   correction='continuous masonry through roof instead of a half-height roof block inside the chimney')
    p.validation=dict(upper_and_lower_chimney_connected=True,source_offsets_verified=True,game_tested=False)
    return p

if __name__=='__main__':
    import argparse
    from apply_rookie_village import run
    a=argparse.ArgumentParser();a.add_argument('--apply',action='store_true')
    run(a.parse_args().apply,('rookie_chimney_joint',),prefix='rookie-chimney-joint-')
