"""Compatibility entry point for the original asset generation command."""
from pathlib import Path
import runpy

runpy.run_path(str(Path(__file__).resolve().parents[1] / 'art' / 'build_glasses.py'), run_name='__main__')
runpy.run_path(str(Path(__file__).resolve().with_name('generate_monocle.py')), run_name='__main__')
