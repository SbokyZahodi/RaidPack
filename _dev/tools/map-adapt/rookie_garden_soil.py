"""Stabilize the dead shrubs in the abandoned beds on valid coarse dirt."""
import itertools
from dress_nii_offices import OfficePlan
from dress_agroprom import state
from nbtlib import get

def build(view):
    p=OfficePlan(view)
    p.bounds=[(-4440,-4356,69,70,3795,3841)]
    for x,z in itertools.product(range(-4440,-4355),range(3795,3842)):
        if get(view.block((x,70,z)),'Name')=='minecraft:dead_bush':
            q=x,69,z
            assert get(view.block(q),'Name')=='minecraft:grass_block'
            assert q not in view.entities
            p.edits[q]=state('coarse_dirt')
    assert len(p.edits)==18
    p.summary=dict(purpose='unworked soil under abandoned garden shrubs',cells=18)
    p.validation=dict(shrub_support='coarse dirt accepted by vanilla DeadBushBlock',existing_shrubs=18)
    return p
