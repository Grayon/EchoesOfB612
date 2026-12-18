"""Four double-acting oleos. All moving profiles stay circular during retraction.

Dimensions are in the unmodified pilot frame, in metres. +Y is forward.
The short exposed pistons and skis telescope *into* the pressure saddles.
Only the end stops are part of the hull. No vertex is squashed or sheared.
"""
from mesh import *
from harbor import DECK

SKI_X, SKI_SPAN = 1.48, 1.28
SOCKET_X, SOCKET_SPAN, SOCKET_Z = 1.12, .88, -2.62
ANKLE_Z = DECK.z + .15
STROKE = .88
DAMPER_RATIO = .582
CORNERS = tuple((side, front, ("L" if side < 0 else "R") + ("F" if front > 0 else "A"))
                for side in (-1, 1) for front in (1, -1))
NAMES = {part + tag for _, _, tag in CORNERS for part in ("Oleo", "Ski")}


def ski_mount(side, fore):
    return V((side * SOCKET_X, DECK.y + fore * SOCKET_SPAN, SOCKET_Z))


def axle(side, fore):
    return V((side * SKI_X, DECK.y + fore * SKI_SPAN, ANKLE_Z))


def offsets(t):
    """Deployment is 0 at the pier and 1 above the approach envelope."""
    for side, fore, tag in CORNERS:
        delta = (ski_mount(side, fore) - axle(side, fore)) * (STROKE * t)
        yield "Oleo" + tag, delta * DAMPER_RATIO
        yield "Ski" + tag, delta


def pose(objects, t):
    for name, offset in offsets(t):
        objects[name].location = offset


def saddle(p, u, side, fore):
    # A formed socket flows out of the rounded keel. The broad shoulder tapers
    # to a double-lipped seal. The polished witness line continues round the back.
    section("Hull")
    axis = V((side*.18, fore*.21, -1)).normalized()
    lathe(p,axis,[(-1.10,.29),(-.86,.409),(-.59,.448),(-.39,.427),
                  (-.21,.353),(-.09,.289),(.025,.245),(.067,.219)],"iron",14,stretch=1.26,caps=False)
    lathe(p,axis,[(-.46,.451),(-.424,.460),(-.38,.443),(-.20,.369),
                  (-.144,.327)],"teal",14,stretch=1.26,caps=False)
    lathe(p,axis,[(-.176,.354),(-.148,.340),(-.127,.313)],"brass",14,stretch=1.26,caps=False)
    lathe(p,u,[(-.082,.276),(-.048,.284),(.068,.241),(.093,.208),(.093,.157),
               (.058,.151),(-.082,.157)],"charcoal",14,True,True)
    lathe(p,u,[(.028,.262),(.046,.260),(.071,.245)],"copper",14,caps=False)
    # The spring passes *inside* the 155 mm guide, including its end caps.
    lathe(p,u,[(.071,.210),(.091,.210),(.105,.199),(.105,.161),(.081,.158)],
          "brass",14,caps=False)


def runner(q):
    # Rolled ends, a keel strip that touches the planks, shouldered sides and a
    # dark rubber insert. Independent forged ears hold the full width cross-pin.
    shape = [(-.445,.119,.47),(-.423,.083,.69),(-.367,.031,.88),
             (-.292,.005,.985),(-.245,0,1),(.245,0,1),(.298,.005,.99),
             (.363,.028,.91),(.425,.079,.69),(.476,.154,.40)]
    def skins(profile, finish, close=False):
        rows = [[(q.x+x*.148*f, q.y+y, DECK.z+z+h) for x,h in profile] for y,z,f in shape]
        strip(rows,finish,True,wrap=close)
        if close:
            emit(rows[0],[tuple(range(len(profile)))],finish)
            emit(rows[-1],[tuple(reversed(range(len(profile))))],finish)
    skins([(-.84,0),(-1,.018),(-.985,.045),(-.82,.063),(.82,.063),(.985,.045),
           (1,.018),(.84,0)],"charcoal",True)
    skins([(-1.005,.022),(-1.005,.040),(-.936,.053)],"brass")
    skins([(.936,.053),(1.005,.040),(1.005,.022)],"brass")
    skins([(-.61,.062),(-.56,.072),(.56,.072),(.61,.062)],"copper")
    for d in (-1,1):
        # Web plate, cast cheeks and a crowned, recessed pivot.
        profile = [(-.27,.062),(-.19,.099),(-.104,.175),(-.06,.228),
                   (.06,.228),(.104,.175),(.19,.099),(.27,.062)]
        rows = [[V((q.x + x*d, q.y+y, DECK.z+z)) for y,z in profile] for x in (.069,.108)]
        strip(rows,"iron",False,reverse=d<0,wrap=True)
        emit(rows[1],[tuple(range(len(profile)))],"iron")
        lathe(q,d*X,[(.101,.091),(.116,.094),(.132,.082),(.132,.049),
                     (.126,.045)],"copper",12,caps=False)
        tube(q+d*X*.125,q+d*X*.145,.043,"aluminium",6,.036)
    drum(q,X,.066,.208,"graphite",12)


def leg(side, fore, tag):
    p, q = ski_mount(side,fore), axle(side,fore)
    a,b,u = axes(q-p)
    saddle(p,u,side,fore)
    section("Oleo"+tag)
    # Forged outer sleeve with a tapered shoulder and a recessed wire coil.
    lathe(p,u,[(-.086,.112),(.185,.116),(.242,.10),(.277,.077),
               (.634,.077),(.677,.113),(.81,.108),(.864,.072)],"iron",12)
    for start,end in ((.185,.25),(.65,.716)):
        lathe(p,u,[(start,.122),(start+.009,.142),(end-.01,.142),(end,.127)],
              "copper",12,caps=False)
        lathe(p,u,[(start+.018,.145),(start+.033,.145)],"brass",12,caps=False)
    lathe(p,u,[(.72,.111),(.8,.111)],"teal",12,caps=False)
    lathe(p,u,[(.782,.107),(.812,.116),(.859,.102),(.869,.069)],"brass",12,caps=False)
    turns = 5
    steps = 10 * turns
    path = [p+u*(.246+.413*i/steps)+.109*(a*cos(tau*i/10)+b*sin(tau*i/10))
            for i in range(steps+1)]
    cable(path,.021,"aluminium",5)
    section("Ski"+tag)
    # Polished inner ram stays buried in the sleeve by 95 mm at full droop.
    tube(p+u*.762,q-u*.085,.064,"aluminium",12)
    lathe(q,-u,[(.016,.072),(.105,.095),(.233,.093),(.292,.069)],
          "charcoal",12,caps=False)
    lathe(q,-u,[(.206,.10),(.247,.10)],"brass",12,caps=False)
    lathe(q,-u,[(.286,.077),(.315,.077)],"copper",12,caps=False)
    runner(q)


def gear():
    for side,fore,tag in CORNERS:
        leg(side,fore,tag)
