"""THE DESERT. The pilot's eyes are the origin. +Y is the nose, +Z is up."""
from mesh import *
from gear import gear


EQUATOR = V((0, .22, -.14))
RADIUS = 1.44
SILL = -1.04
PORT = V((0, .44, SILL))
CUT = math.asin((SILL-EQUATOR.z)/RADIUS)
RIM = (-.681, pi+.681)
# Exterior ball and cabin use different radii. The floating inner pressure
# cell stays at pilot scale, so optics, hand positions and comfort stay fixed.
SKIN_SCALE = 1.48
DROP = .51
LIFT_EXIT = V((1.46,.34,-.64))
MERIDIANS = (40, 28)


def canopy_seam(v):
    # Rake the jamb aft at shoulder height. Glass and pressure shell share
    # the same bend, which fades out at the sill and overhead fittings.
    t = max(0, 1-((v.z-EQUATOR.z)/.90)**2)
    return v - Y*(.195*t*t*max(0, 1-((v.y-.22)/.84)**2)**2)


def sill_ring():
    """Exact common perimeter of the floor, both half-shells and the fairing."""
    for start, n, depth in [(0, MERIDIANS[0], RADIUS), (pi, MERIDIANS[1], 2.27)]:
        for i in range(n):
            a = start + pi*i/n
            yield V((RADIUS*cos(a)*cos(CUT), EQUATOR.y+depth*sin(a)*cos(CUT), SILL))


def shell(front):
    """Meridians share a single polar vertex. Trim the belly at the floor plane."""
    n, m = (MERIDIANS[0], 21) if front else (MERIDIANS[1], 13)
    begin = 0 if front else pi
    points, faces = [], []
    for j in range(m):
        alt = CUT + (pi/2-CUT)*j/m
        for i in range(n+1):
            az = begin + pi*i/n
            points.append(EQUATOR + V((RADIUS*cos(az)*cos(alt),
                (RADIUS if front else 2.27)*sin(az)*cos(alt), RADIUS*sin(alt))))
            if i and j:
                k = len(points)-1
                faces.append((k-n-2, k-n-1, k, k-1))
    top = len(points)
    points.append(EQUATOR + Z*RADIUS)
    for i in range(top-n-1, top-1):
        faces.append((i, i+1, top))
    emit([canopy_seam(p) for p in points], faces, "CanopyGlass" if front else "iron", True)


def fuselage():
    shell(False)
    # Stepped pressure gland, rolled copper edge and an inset dark rubber seal.
    lathe(EQUATOR, -Y, [(-.083,1.443),(-.044,1.507),(.138,1.505),(.165,1.468),
                        (.16,1.335),(-.061,1.364)], "charcoal", 42, True, True, angle=RIM, conform=canopy_seam)
    lathe(EQUATOR, -Y, [(-.092,1.452),(-.061,1.505),(.043,1.514),(.064,1.482),
                        (.04,1.449),(-.087,1.38)], "copper", 44, True, True, angle=RIM, conform=canopy_seam)
    for h,r,t,mat in [(.085,1.397,.016,"brass"),(.092,1.371,.012,"rubber"),
                       (-.059,1.497,.014,"brass")]:
        hoop(EQUATOR+Y*h, -Y, r, t, mat, 42, 4, angle=RIM, conform=canopy_seam)
    for i in range(39):
        a = -.64+(pi+1.28)*i/38
        v = X*cos(a)+Z*sin(a)
        pt = canopy_seam(EQUATOR+v*1.433+Y*.086)
        tube(pt, pt+Y*.016, .018, "aluminium", 6, .014)
    # Conformal panels break up the rear shell. Keep the seams recessed.
    def skin(u, a, delta=0):
        return canopy_seam(EQUATOR - Y*(2.27*sin(u)) + (X*cos(a)+Z*sin(a))*(1.44*cos(u)+delta))
    for row, (lo, hi) in enumerate([(.080,.48),(.486,.84),(.846,1.24)]):
        for j in range(10):
            a = -.66 + (pi+1.32)*j/10
            w = (pi+1.32)/10-.008
            mat = ("copper" if j in (0,9) or (j in (4,5) and row==1) else
                   "charcoal" if (j+row)%4==0 else "iron")
            strip([[skin(lo+(hi-lo)*k/3, a+w*i/4, .022) for i in range(5)]
                   for k in range(4)], mat)
            if row == 0:
                v = X*cos(a)+Z*sin(a)
                for u in (.136,.42):
                    p = skin(u,a+.031,.015)
                    tube(p,p+v*.019,.015,"brass",5)
    for u in (.48, .841, 1.24):
        hoop(EQUATOR-Y*(2.27*sin(u)), -Y, 1.44*cos(u)+.015, .028,
             "charcoal" if u<1 else "brass", 30, 4, angle=RIM)
    # Lower lip follows the truncated hemisphere and ties the lamp cheeks to the floor.
    for h, r, size, mat in [(-.98,1.174,.034,"iron"),(-1.022,1.153,.016,"copper")]:
        hoop((0,.22,h), Z, r, size, mat, 34, 4, angle=(0,pi))
    for s in (-1,1):
        lamp = V((s*1.15,.42,-.839))
        beam((s*1.32,.12,-.57), (s*1.05,.28,-.96), .26,.28,"charcoal",.045)
        lathe(lamp,Y,[(-.38,.135),(-.29,.212),(-.09,.187),(-.018,.147)],"iron",22)
        hoop(lamp-.049*Y,Y,.155,.022,"copper",22,5)
        hoop(lamp-.006*Y,Y,.119,.018,"brass",22,6)
        lathe(lamp,Y,[(-.023,.113),(0,.103),(.025,.068),(.032,.029)],"lamplight",20)
        # Auxiliary ventral attitude nozzle, concentric with the lift effect.
        p = V((s*LIFT_EXIT.x,LIFT_EXIT.y,LIFT_EXIT.z))
        beam(p+.12*Z,(s*1.29,.085,-.39),.18,.19,"iron",.032)
        lathe(p,-Z,[(-.15,.11),(-.065,.086),(0,.108),(0,.077),(-.07,.057)],
              "charcoal",14,True,True)
        hoop(p+.012*Z,Z,.103,.011,"brass",14,4)


def stabilizers():
    # Airfoil sections taper in chord and thickness and sweep back towards the tips.
    for s in (-1,1):
        def wing(t, chord, height):
            # The root grows around the intake. The trailing edge has a gentle aft sweep.
            return V((s*(1.23+t*1.32), .060-.918*t-(1.53-.85*t)*chord,
                      -.105-.12*t+height*(1.14-.65*t)))
        shape = [(0,0),(.054,.079),(.23,.108),(.79,.067),(1,.013),
                 (1,-.016),(.79,-.046),(.19,-.074),(.045,-.053),(0,0)]
        for i in range(len(shape)-1):
            mat = "copper" if i in (0,8) else "charcoal" if i in (3,4) else "iron"
            strip([[wing(t,*k) for k in shape[i:i+2]] for t in (0,.34,.78,1)],
                  mat, False, reverse=s<0)
        for t in (.34,.78):
            cable([wing(t,*k) for k in shape[:5]], .011, "charcoal", 4)
        for f,h in ((.23,.108),(.79,.067)):
            for j in range(8):
                p = wing(.25+.094*j,f,h)
                tube(p-.004*Z,p+Z*.011,.014,"brass",5)
        p = V((s*2.55,-1.19,-.225))
        lathe(p,Y,[(-.56,.035),(-.43,.081),(-.14,.111),(.21,.109),(.35,.089),(.45,.045)],
              "charcoal",16)
        lathe(p,Y,[(.19,.11),(.26,.107),(.375,.089),(.45,.054)],"copper",16)
        drum(p+Y*.456,Y,.051,.048, "ember" if s<0 else "ice",12)
        lathe(p,Y,[(-.527,.054),(-.489,.066),(-.448,.077)],"brass",12,caps=False)
        tube(p-.513*Y,p-.553*Y,.048,"ember" if s<0 else "ice",10,.039)
        # Flank bearing, raised copper hub and machined intake vanes.
        hub = V((s*1.365,-.55,-.118))
        drum(hub,s*X,.399,.24,"charcoal",24,.04)
        hoop(hub+s*.124*X,X,.342,.032,"copper",26,6)
        hoop(hub+s*.135*X,X,.265,.013,"aluminium",24,5)
        # A forged, tapered socket seats the spar inside the bearing.
        lathe(hub,s*X,[(.094,.188),(.15,.205),(.22,.165),(.51,.073)],
              "iron",12,stretch=.83)
        drum(hub+s*.167*X,s*X,.198,.039,"copper",12)
        for j in range(12):
            a = tau*j/12
            beam(hub+X*(s*.13)+.167*(Y*cos(a)+Z*sin(a)),
                 hub+X*(s*.131)+.25*(Y*cos(a+.24)+Z*sin(a+.24)),.024,.022,"iron")
    # Swept vertical stabilizer with a separate rudder seam and rolled edges.
    outline = [(-.66,1.04),(-.81,1.32),(-1.47,1.745),(-1.78,1.775),
               (-1.84,1.724),(-1.66,.70),(-1.19,.78)]
    vs = [(s*(.145-.048*z),y,z) for s in (-1,1) for y,z in outline]
    n = len(outline)
    emit(vs,[tuple(reversed(range(n))),tuple(range(n,2*n))]+[
         (i,(i+1)%n,n+(i+1)%n,n+i) for i in range(n)],"copper",bevel=.026)
    for s in (-1,1):
        cable([(s*(.145-.048*z),y,z) for y,z in [(-1.56,.91),(-1.716,1.679),(-1.39,1.679)]],
              .012,"charcoal",5)
        beam((s*.098,-.72,1.157),(s*.098,-1.66,.82),.105,.114,"iron",.018)
        # Swept two-tone enamel flash. It follows the tapered rudder surface.
        for z,h,mat in ((1.36,.146,"teal"),(1.547,.026,"brass")):
            def accent(y,v):
                return V((s*(.149-.048*v),y,v))
            strip([[accent(-1.746-.16*(v-1.36),v),accent(-1.025-1.37*(v-1.36),v)]
                   for v in (z,z+h)],mat)
        for k in range(4):
            z = 1.17+.149*k
            p = V((s*(.145-.048*z),-1.55-.04*k,z))
            tube(p,p+s*X*.012,.015,"brass",5)


def nozzle(exit_point, radius, depth, main=False):
    """All dimensions relative to the exhaust plane. The bore is recessed, never capped at exit."""
    p, r, d = exit_point, radius, depth
    n = 26 if main else 16
    profile = [(-d,.81*r),(-.78*d,.70*r),(-.47*d,.77*r),(-.09*d,.99*r),
               (0,r),(0,.89*r),(-.45*d,.665*r),(-.84*d,.51*r)]
    lathe(p,-Y,profile,"charcoal",n,True,True)
    for j in range(n//2):
        a = j*tau*2/n
        v = X*cos(a)+Z*sin(a)
        beam(p+.73*d*Y+v*(r*.72),p+.065*d*Y+v*(r*.991),r*.073,r*.065,"iron")
    # A rolled bronze lip and recessed enamel backing. The bevel remains
    # readable against the unlit side of the ship from the boardwalk.
    lathe(p,-Y,[(-.138*d,.99*r),(-.028*d,1.036*r),(.012*d,1.015*r),
                (.012*d,.915*r),(-.025*d,.872*r)],"brass" if main else "copper",n,caps=False)
    hoop(p+.77*d*Y,Y,r*.72,r*.061,"copper",n,4)
    tube(p+.92*d*Y,p+.805*d*Y,.565*r,"graphite",n)
    hoop(p+.797*d*Y,-Y,r*.407,r*.036,"ice",n,3)
    lathe(p,-Y,[(-.61*d,.588*r),(-.526*d,.618*r)],"copper",n,caps=False)
    if main:
        # Inward-rolled turbine leaves. Each one ends in a thin ceramic
        # heat shield around the blue pilot ring, clear of the throat.
        for k in range(13):
            a = k*tau/13
            def blade(deep, radius, phi):
                return p + d*deep*Y + r*radius*(X*cos(a+phi) + Z*sin(a+phi))
            strip([[blade(h,r0,tw),blade(h,r0,tw+.409)] for h,r0,tw in
                   [(.055,.872,.00),(.19,.772,.06),(.47,.637,.137),(.64,.559,.26)]],
                  "iron")
            strip([[blade(h,r0,tw),blade(h,r0,tw+.064)] for h,r0,tw in
                   [(.064,.857,0),(.19,.757,.06),(.47,.626,.137)]],
                  "aluminium")
        lathe(p,-Y,[(-.446*d,.656*r),(-.40*d,.675*r)],"lamplight",n,caps=False)
        lathe(p,-Y,[(-.769*d,.313*r),(-.75*d,.232*r)],"brass",n,caps=False)
        tube(p+.77*d*Y,p+.74*d*Y,.115*r,"ice",12,.086*r)
        # A narrow teal cowl behind the exhaust, like the bow coaming.
        lathe(p,Y,[(.823*d,.912*r),(1.01*d,1.16*r),(1.19*d,1.154*r)],
              "teal",n,caps=False)
        lathe(p,Y,[(.906*d,1.038*r),(.947*d,1.094*r)],"brass",n,caps=False)


def saddle(v):
    """Form the buried side of each tank to the pressure liner, leaving its outer arc round."""
    radius = .995 + .405*max(0,1.18+v.y)
    limit = math.sqrt(max(0,radius**2-(v.z+.14)**2))
    # A smooth maximum keeps the buried cap triangles distinct at the seam.
    x = .5*(abs(v.x)+limit+math.hypot(abs(v.x)-limit,.028))
    return V((math.copysign(x,v.x),v.y,v.z))


def stern_trim():
    """The blue enamel band from the bow returns under the main bell."""
    def band(height, proud, span=.79):
        def vertex(x):
            r = 1-((height-EQUATOR.z)**2+x*x)/RADIUS**2
            return V((x,EQUATOR.y-2.27*math.sqrt(r)-proud,height))
        return [vertex(span*k/9) for k in range(-9,10)]
    strip([band(h,.032) for h in (-1.014,-.953,-.83,-.737)],"teal")
    for z, mat, depth in [(-.997,"brass",.012),(-.968,"charcoal",.014),
                          (-.766,"copper",.021)]:
        cable(band(z,.046),depth,mat,4)
    # Rolled louvers follow the curvature, instead of lying flat on the paint.
    for z,w in [(-.829,.52),(-.886,.43),(-.943,.34)]:
        strip([band(z+.011,.054,w),band(z-.003,.076,w),band(z-.015,.049,w)],"brass")
    for p in band(-.862,.049)[1::2]:
        if abs(p.x) > .53:
            tube(p,p-.024*Y,.023,"lamplight",8,.017)


def engines():
    stern_trim()
    drum((0,-1.88,-.1),Y,.611,.24,"iron",32,.048)
    nozzle(V((0,-2.42,-.10)),.543,.437,True)
    for s in (-1,1):
        for z in (.52,-.58):
            p = V((s*1.08,-1.96,z))
            lathe(p,Y,[(.319,.195),(.37,.279),(.458,.343),(.995,.343),
                       (1.12,.318),(1.23,.235),(1.28,.097)],"copper",16,conform=saddle)
            lathe(p,Y,[(.523,.348),(.958,.348)],"iron",16,caps=False,conform=saddle)
            for h in (.494,.972):
                lathe(p,Y,[(h-.051,.342),(h-.04,.371),(h+.048,.371),(h+.06,.339)],
                      "charcoal",16,caps=False,conform=saddle)
                hoop(p+(h+.023)*Y,Y,.371,.012,"brass",16,4,conform=saddle)
                for j in range(5):
                    a = (j-2)*.5
                    v = s*X*cos(a)+Z*sin(a)
                    tube(p+h*Y+v*.36,p+h*Y+v*.383,.016,"aluminium",5)
            nozzle(p,.264,.359)
            sign = 1 if z>0 else -1
            pipe = [(s*x,y,z+sign*h) for x,y,h in
                    [(1.28,-.97,.13),(1.455,-.84,.165),(1.51,-.71,.165),
                     (1.50,-.46,.158),(1.438,-.355,.155),(1.28,-.305,.11)]]
            swept(pipe,.045,"copper",6)
            for k in (0,-1):
                pt = V(pipe[k])
                tube(pt,pt+X*(s*.099),.073,"brass",10)
            swept([(s*1.1,-1.44,z+sign*.29),(s*.88,-1.56,z+sign*.38),
                   (s*.68,-1.62,z+sign*.35),(s*.42,-1.61,z+sign*.16)],.033,"aluminium",5)
        swept([(s*.45,.11,1.16),(s*.52,-.11,1.29),(s*.57,-.55,1.22),
               (s*.66,-.9,1.109),(s*.88,-1.18,.72)],.047,"brass",6)
        for h in (.08,.32,.59):
            drum((s*(.49+h*.21),-h,1.28-h*.13),Y,.068,.067,"charcoal",9)


def skin_point(p):
    return V(p)*SKIN_SCALE - DROP*Z


def lower_hull():
    """Double-curved keel with a real, splayed sight tunnel around the hatch."""
    inner = list(sill_ring())
    edge = [skin_point(v) for v in inner]
    # A bronze coaming drops away from the cockpit floor, backing the glass.
    # Keep the horizontal sliding door pocket above the pressure fairing.
    def lip(t,z):
        # Broad at the doors, shallow at the centre. A continuous half ellipse
        # carries the instrument pod without a flat spot across the nose.
        out = []
        for v,w in zip(inner,edge):
            p = v.lerp(w,t)
            p.y -= max(v.y-EQUATOR.y,0)*(SKIN_SCALE-1)*t*.96
            p.z = z
            out.append(p)
        return out
    strip([inner,lip(.09,-1.045),lip(.79,-1.09),lip(1.08,-1.18)],"iron",reverse=True,wrap=True)
    strip([lip(1.08,-1.18),lip(1.13,-1.58),lip(1.01,-1.89)],"teal",reverse=True,wrap=True)
    strip([lip(1.01,-1.89),edge],"charcoal",reverse=True,wrap=True)
    # Nested brass beading, inset vents and an enamel compass medallion.
    def fascia(x,z,proud=.0):
        t = 1.08+.05*(-z-1.18)/.4
        rad = RADIUS*cos(CUT)
        v = math.sqrt(1-(x/(rad*(1+.48*t)))**2)
        return V((x,.22*(1+.48*t)+rad*(1+.0192*t)*v+proud,z))
    for h,mat,thick in [(-1.17,"brass",.018),(-1.22,"charcoal",.024),
                        (-1.59,"copper",.029),(-1.68,"brass",.013)]:
        cable([fascia(k*.099,h,.017) for k in range(-15,16)],thick,mat,4)
    for side in (-1,1):
        for i in range(3):
            start,end = .132,1.17-.201*i
            height = -1.287-i*.092
            def slat(offset,depth):
                return [fascia(side*(start+(end-start)*j/7),height+offset,depth) for j in range(8)]
            strip([slat(.027,.012),slat(-.032,.012)],"graphite")
            strip([slat(.012,.031),slat(.0,.046),slat(-.012,.034)],"brass")
        for j in range(4):
            v = fascia(side*(1.00+j*.077),-1.517,.016)
            tube(v,v+.025*Y,.014,"aluminium",5)
    center = fascia(0,-1.395,.054)
    lathe(center,Y,[(-.081,.183),(-.034,.218),(.009,.212),(.039,.18),
                    (.041,.164),(.029,.152)],"copper",24,caps=False)
    hoop(center+.038*Y,Y,.163,.013,"brass",24,4)
    tube(center,center+.034*Y,.158,"graphite",24)
    rays = [center+.043*Y + (X*cos(a*pi/4)+Z*sin(a*pi/4))*(.133 if a%2==0 else .033)
            for a in range(8)]
    emit([center+.081*Y]+rays,[(0,1+i,1+(i+1)%8) for i in range(8)],"ivory")
    # Thin nested reveals follow the glass curvature. Profile changes catch
    # the light, even when the sun is behind the cabin.
    def bow(h,extra=0):
        radius = math.sqrt((RADIUS*SKIN_SCALE)**2-(h-skin_point(EQUATOR).z)**2)
        return arc_points((0,.22*SKIN_SCALE,h),radius+extra,.08,pi-.08,32)
    strip([bow(-2.02,.026),bow(-1.927,.038),bow(-1.78,.026),bow(-1.728,.013)],"teal")
    for h,t,mat in [(-1.991,.032,"copper"),(-1.93,.012,"brass"),
                    (-1.764,.016,"brass"),(-1.732,.024,"charcoal")]:
        cable(bow(h,.04),t,mat,5)
    # Narrow brass inlays, dark rubber below the glass, flush screw heads.
    for p in bow(-1.841,.021)[1::2]:
        v = (p-skin_point(EQUATOR)).normalized()
        tube(p,p+.031*v,.018,"brass",6,.013)
    # Sight opening flares toward the exterior. Its centre follows the pilot's
    # downward line of sight. All cross-sections include the vertical beam too.
    base = V((0,.81,-2.439))
    bore = [base + V((v.x-base.x,v.y-base.y,0)).normalized()*.922 for v in edge]
    def row(t):
        drop = .39 * math.sqrt(1-(1-t)**2.25)
        return [V((p.x,p.y,edge[0].z-drop)) for p in
                [v.lerp(w,t) for v,w in zip(edge,bore)]]
    for mat, knots in [("iron",[0,.022,.085]),("teal",[.085,.18,.30]),
                       ("charcoal",[.30,.48,.72,1])]:
        strip([row(t) for t in knots],mat,reverse=True,wrap=True)
    for t,rad,mat in [(.028,.023,"copper"),(.095,.011,"brass"),(.30,.017,"iron")]:
        seam = row(t)
        cable(seam+seam[:1],rad,mat,4)
    for v in row(.202)[::3]:
        tube(v+Z*.008,v-Z*.019,.019,"brass",5,.012)
    # Inside the footwell, a flared lip keeps the cast metal out of the
    # projected landing circle. The split doors move above this well.
    rim = [PORT+V((v.x-base.x,v.y-base.y,0)).normalized()*.58-Z*.333 for v in bore]
    strip([rim,row(1)],"graphite",wrap=True)
    for r,t,mat in [(.942,.055,"iron"),(.904,.020,"brass"),(.878,.011,"lamplight")]:
        hoop(base,Z,r,t,mat,42,4)


def liner():
    # Return the cabin lining to the enlarged pressure rim. A curved shoulder
    # and a narrow seal leave the pilot's view free of vertical screen pillars.
    def cap(t):
        out = []
        for i in range(35):
            # End above the two straight door pockets below the armrests.
            a = -.20+(pi+.40)*i/34
            bearing = X*cos(a) + Z*sin(a)
            v = V((0,.067,-.14)) + bearing*1.354
            w = skin_point(canopy_seam(EQUATOR+Y*.145+bearing*1.396))
            out.append(v.lerp(w,t) - Y*(.087*sin(pi*t)))
        return out
    strip([cap(t) for t in (0,.22,.64,.85,1)],"iron")
    for t,mat in ((.71,"charcoal"),(.86,"brass")):
        cable(cap(t),.018,mat,5)


def hatch():
    """Two armoured half-rims around a clear, uncapped optical port."""
    center = PORT - .258*Z
    for side, name in [(-1,"PortDoor"), (1,"StarDoor")]:
        section(name)
        mid = 0 if side>0 else pi
        a,b = mid-pi/2+.005,mid+pi/2-.005
        for mat, profile in [
            ("iron",[(.405,-.029),(.459,-.038),(.531,-.016),(.535,.016),
                     (.466,.041),(.405,.022),(.405,-.029)]),
            ("brass",[(.43,-.037),(.457,-.041)]),
            ("lamplight",[(.461,-.039),(.472,-.036)]),
        ]:
            strip([arc_points(center+Z*h,r,a,b,22) for r,h in profile],mat)
        for j in range(9):
            t = a + (b-a)*(j+.5)/9
            drum(center + .502*(X*cos(t)+Y*sin(t)) - Z*.026,Z,.010,.014,"brass",6)


def hull():
    section("CanopyGlass")
    shell(True)
    section("Hull")
    fuselage()
    stabilizers()
    engines()
    for group_name in ("Hull", "CanopyGlass"):
        for points, _, _, _, _ in groups[group_name]:
            points[:] = [skin_point(p) for p in points]
    liner()
    lower_hull()
    hatch()
    gear()
