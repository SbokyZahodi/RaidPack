"""Guarded, local visual sample; the full fence is authored after its review."""
from rookie_timber_fences import build_sample as build

if __name__=='__main__':
    import argparse
    from apply_rookie_village import run
    a=argparse.ArgumentParser();a.add_argument('--apply',action='store_true')
    run(a.parse_args().apply,('rookie_fence_sample',),prefix='rookie-fence-sample-')
