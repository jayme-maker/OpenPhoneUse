"""Source of the app icon: icon.svg and icon-light.svg (both the same flat cobalt design).

The chosen design (alt-2b2-rounder): deep-blue tile #1638C9 with the white capsule-eye monogram
and rounder capsule corners. Dark and light modes share it: flat solid colors only, no gradients
or glows.

Run it in this folder. It writes the two 1024 tiles and the 432 px adaptive layers as SVG
(icon-bg.svg, icon-fg.svg); the 108dp adaptive canvas maps the 1024 tile to the 72dp visible
window. The PNGs in this folder and in app/src/main/res/drawable-nodpi (light) and
drawable-night-nodpi (dark) are those SVGs rendered in Chrome:

  icon.svg / icon-light.svg -> icon-1024.png, icon-512.png (and icon-light-*)
  icon-bg.svg / icon-fg.svg -> 432 px ic_launcher_background.png / ic_launcher_foreground.png
"""
from pathlib import Path

TILE = '#1638C9'   # deep calmer cobalt
INK = '#FFFFFF'    # white mark
RX = 232           # rounded tile corner radius

# The Nungil mark: an eye whose pupil looks along a trail (길) — the way it opens.
EYE = 'M218,474 C218,369 303,284 408,284 L616,284 C721,284 806,369 806,474 L806,550 C806,655 721,740 616,740 L408,740 C303,740 218,655 218,550 Z'
IRIS = 'M330,480 C330,403 403,340 470,340 L554,340 C621,340 694,403 694,480 L694,544 C694,621 621,684 554,684 L470,684 C403,684 330,621 330,544 Z'
TRAIL = 'M620,560 L680,560 C700,560 716,576 716,596 L716,620 C716,640 700,656 680,656 L620,656 Z'
DOT = (650, 608, 20)

# IRIS ∪ TRAIL as one outline (the trail crosses the iris's lower-right curve at (692.63,562.25)
# and its bottom edge at (633.46,656)); used where the cutouts must be transparent, not painted.
CUTOUT = ('M692.63,562.25 C706.33,567.32 716,580.45 716,596 L716,620 C716,640 700,656 680,656 '
          'L633.46,656 C609.53,673.57 581.27,684 554,684 L470,684 C403,684 330,621 330,544 '
          'L330,480 C330,403 403,340 470,340 L554,340 C621,340 694,403 694,480 L694,544 '
          'C694,550.18 693.53,556.27 692.63,562.25 Z')

HEAD = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="{vb}" width="{w}" height="{w}">\n'
TILE_HEAD = HEAD.format(vb='0 0 1024 1024', w=1024)
LAYER_HEAD = HEAD.format(vb='-256 -256 1536 1536', w=432)


def write(name, text):
    Path(name).write_text(text, encoding='utf8', newline='\n')


def tile_svg(note):
    return (TILE_HEAD
            + f'<defs>\n<clipPath id="tile"><rect width="1024" height="1024" rx="{RX}"/></clipPath>\n</defs>\n'
            + f'<!-- Nungil (눈길), {note}: an eye whose pupil trails light along the way. -->\n'
            + '<g clip-path="url(#tile)">\n'
            + f'<rect width="1024" height="1024" fill="{TILE}"/>\n'
            + '<g transform="translate(512 512) scale(1.0) translate(-512 -512)">\n'
            + f'<!-- Bold rounded eye shape as capsule -->\n<path d="{EYE}" fill="{INK}"/>\n'
            + f'<!-- Inner negative space: smaller capsule (the \'iris\') -->\n<path d="{IRIS}" fill="{TILE}"/>\n'
            + f'<!-- Path/trail from inner capsule lower-right as rounded rect cutout -->\n<path d="{TRAIL}" fill="{TILE}"/>\n'
            + f'<!-- Small white dot at trail end -->\n<circle cx="{DOT[0]}" cy="{DOT[1]}" r="{DOT[2]}" fill="{INK}"/>\n'
            + '</g>\n</g>\n</svg>\n')


def bg_svg():
    return (LAYER_HEAD
            + '<!-- Adaptive background: full-bleed deep-blue tile; the launcher applies the mask. -->\n'
            + f'<rect x="-256" y="-256" width="1536" height="1536" fill="{TILE}"/>\n</svg>\n')


def fg_svg():
    return (LAYER_HEAD
            + '<!-- Adaptive foreground: white mark with transparent cutouts, 1024 tile inside the 72dp window. -->\n'
            + '<g transform="translate(512 512) scale(1.0) translate(-512 -512)">\n'
            + f'<path d="{EYE} {CUTOUT}" fill="{INK}" fill-rule="evenodd"/>\n'
            + f'<circle cx="{DOT[0]}" cy="{DOT[1]}" r="{DOT[2]}" fill="{INK}"/>\n'
            + '</g>\n</svg>\n')


if __name__ == '__main__':
    write('icon.svg', tile_svg('deeper blue, rounder capsule'))
    write('icon-light.svg', tile_svg('deeper blue, rounder capsule'))
    write('icon-bg.svg', bg_svg())
    write('icon-fg.svg', fg_svg())
