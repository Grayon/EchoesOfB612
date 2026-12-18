"""The complete launch pier and local landscape detach as one Harbor mesh."""
from mesh import *


DECK = V((0, -.45, -4.20))
RADIUS = 4.95
PIER_X, PIER_WIDTH = 2.65, 2.40
PIER_LEFT, PIER_RIGHT = PIER_X-PIER_WIDTH/2, PIER_X+PIER_WIDTH/2
PIER_FAR, PIER_JOIN = -9.64, -4.65
BOARDING_RING = V((2.10, .35, DECK.z+.002))
APRON = (1.1, 4.2, PIER_FAR-.40, -4.4)


def bollard(p, height):
    # Stepped protective cap, tapered foot and a warm frosted lens.
    lathe(p,Z,[(0,.132),(.084,.112),(.112,.072),(height,.068),
               (height+.04,.098)],"charcoal",9)
    lathe(p,Z,[(height+.04,.086),(height+.19,.077)],"lamplight",9,caps=False)
    lathe(p,Z,[(height+.19,.105),(height+.22,.106),(height+.255,.048)],"brass",9)
    for side in (-1,1):
        box(p+X*(side*.077)+Z*(height+.114),(.014,.021,.173),"iron")


def inlaid_ring(r, width, mat, p=DECK+.001*Z, arc=(0,tau)):
    n = math.ceil((arc[1]-arc[0])/tau*(72 if r>3 else 52))
    strip([arc_points(p,x,*arc,n) for x in (r+width/2,r-width/2)],mat,False)


def boarding_mark():
    # Interrupted cyan enamel in a narrow brass bezel. Leave bare cedar at centre.
    inlaid_ring(.255,.018,"brass",BOARDING_RING)
    inlaid_ring(.209,.006,"brass",BOARDING_RING)
    for j in range(4):
        a = pi*j/2
        inlaid_ring(.231,.012,"ice",BOARDING_RING,(a+.10,a+pi/2-.10))
        inlay(BOARDING_RING+.231*V((cos(a),sin(a),0)),.022,.017,"brass",
              Matrix.Rotation(a,3,'Z'))


def platform():
    p = DECK
    lathe(p,Z,[(-.67,4.71),(-.31,4.94),(-.18,4.96),(-.084,4.94)],"stone",64)
    lathe(p,Z,[(-.205,4.96),(-.158,4.99),(-.032,4.99),(-.002,RADIUS),(-.002,4.874)],
          "iron",72,caps=False)
    # Trim the cedar at the joint, so there is never a second coplanar surface
    # below the approach planks. Keep the grain along each timber's long axis.
    for j in range(-18,19):
        edges = [j*.265-.1295,j*.265+.1295]
        # Split at both jambs. On the outboard side the cedar continues past
        # the arc to bridge the distance to the square end of the pier.
        for x in (PIER_LEFT,PIER_RIGHT):
            for i in (0,1):
                if abs(edges[i]-x)<.015:
                    edges[i] = x + (.002 if i==0 else -.002)
        joins_pier = PIER_LEFT < sum(edges)/2 < PIER_RIGHT
        halves = [math.sqrt((RADIUS-.011)**2-x*x) for x in edges]
        steps = math.ceil(2*max(halves)/2.6)
        # Cut the end grain on the circle, including the two outermost timbers.
        for k in range(steps):
            corners = []
            for x,half in zip(edges,halves):
                start = PIER_JOIN-p.y if joins_pier else -half
                length = (half-start)/steps
                # Stagger the butt joints, leaving the centre on solid cedar.
                stagger = (.16 if j%2 else -.16) if steps>1 else 0
                lo = start+length*k+(stagger+.002 if k else 0)
                hi = start+length*(k+1)+(stagger if k+1<steps else 0)-.002
                corners += [p+X*x+Y*lo, p+X*x+Y*hi]
            emit(corners+[v-.09*Z for v in corners],
                 [(0,2,3,1),(4,5,7,6),(0,1,5,4),(1,3,7,5),(3,2,6,7),(2,0,4,6)],
                 rng.choice(("cedar","cedar","walnut")))
    # Break the rim at the new entrance, the inner band at the four soles,
    # and the outer compass scale where the boarding marker sits.
    for r,w,mat in [(4.904,.126,"charcoal"),(4.48,.035,"brass"),
                    (4.72,.180,"iron"),(4.825,.025,"copper")]:
        inlaid_ring(r,w,mat,arc=(-.53,4.99))
    inlaid_ring(.92,.084,"iron")
    inlaid_ring(1.03,.018,"brass")
    for a in (0,pi):
        inlaid_ring(1.19,.026,"brass",arc=(a-.45,a+.45))
        inlaid_ring(1.19,.026,"brass",arc=(a+.68,a+pi-.68))
    # Leave bare wood below the entire footprint of all four extended skids.
    def under_ski(a):
        return abs(abs(2.25*cos(a))-1.48)<.27 and abs(abs(2.25*sin(a))-1.28)<.57
    for lo,hi in [(.52,.58),(1.01,pi-1.01),(pi-.58,pi+.58),
                  (pi+1.01,tau-1.01),(tau-.58,tau+.21)]:
        inlaid_ring(2.25,.105,"charcoal",arc=(lo,hi))
    boarding_mark()
    for j in range(48):
        a = j*tau/48
        direction = X*cos(a)+Y*sin(a)
        if j in (2,3) or under_ski(a):
            continue
        inlay(p+direction*2.41+Z*.002,.19 if not j%4 else .076,.028,"ivory",
              Matrix.Rotation(a,3,'Z'))
        if j%2 == 0:
            for radius in (2.25,4.72):
                if radius>4 and 4.99<a<tau-.53:
                    continue
                q = p+direction*radius
                tube(q,q+.009*Z,.021,"brass",5)
    for j in range(12):
        a = j*tau/12
        if j!=10:
            bollard(p+(X*cos(a)+Y*sin(a))*4.764,.275)


def boardwalk():
    # One continuous top, with caulk occupying the joints instead of open
    # cracks or overlapping faces. Each cross-plank ends on the same fascia.
    z = DECK.z
    length = PIER_JOIN-PIER_FAR
    middle = (PIER_JOIN+PIER_FAR)*.5
    count = round(length/.208)
    pitch = length/count
    def edge(y):
        return [V((x,y,z)) for x in (PIER_LEFT,PIER_RIGHT)]
    for j in range(count):
        start = PIER_FAR+j*pitch
        end = PIER_FAR+(j+1)*pitch
        strip([edge(start),edge(end-.004)],"cedar" if j%4 else "walnut",False)
        strip([edge(end-.004),edge(end)],"rubber",False)
        y = (start+end)*.5
        for s in (-1,1):
            inlay((PIER_X+s*.98,y,z+.002),.028,.032,"iron")
            if j%2==1:
                inlay((PIER_X+s*.75,y,z+.002),.125,.025,"ivory")
    rim = edge(PIER_FAR)+edge(PIER_JOIN)[::-1]
    bottom = [v-.12*Z for v in rim]
    # The platform already closes the vertical joint. Only skin the three
    # exposed sides, so even the buried end grain has no duplicate faces.
    strip([r[3:]+r[:3] for r in (bottom,rim)],"cedar",False)
    emit(bottom,[(3,2,1,0)],"walnut")
    for s in (-1,1):
        x = PIER_X+s*1.065
        # Carry the outer stringer under the extended cedar to the round base.
        extension = 1.08 if s>0 else 0
        box((x,middle+extension/2,z-.214),(.19,length+extension,.27),"iron",.014)
        box((PIER_X+s*.892,middle,z-.001),(.031,length-.02,.01),"brass")
        spacing = (length-.32)/4
        for j in range(5):
            p = V((x,PIER_JOIN-.16-spacing*j,z))
            box(p+.225*Z,(.137,.137,1.072),"walnut",.011)
            box(p+.667*Z,(.157,.157,.055),"copper")
            if j%2==0:
                bollard(p+.691*Z,.146)
            if j<4:
                cable([p-Y*(spacing*k/8)+Z*(.592-.212*sin(pi*k/8)) for k in range(9)],.018,"canvas",5)
        box((x,middle,z+.172),(.13,4*spacing,.125),"cedar",.011)


def wind_vane(p, scale):
    top = p+Z*(4.11*scale)
    tube(p,top,.084,"iron",10,.034)
    for t in (.06,.58,.97):
        drum(p.lerp(top,t),Z,.103-.039*t,.12,"brass",10)
    for side in (-1,1):
        tube(p+Z*.847,p+Y*(side*.49),.04,"aluminium",6)
    drum(top+Z*.075,Z,.063,.145,"ember",10)
    # Open wind sock with a twisting, drooping throat and alternating dyed bands.
    mouth = top+V((.261,0,-.479))
    hoop(mouth,X,.224,.015,"brass",16,4)
    for k in (-1,1):
        tube(mouth+k*Z*.22,mouth-X*.26,.009,"canvas",5)
    for j in range(6):
        rows = []
        for t in (j/6,(j+1)/6):
            c = mouth+V((t*1.47,.148*sin(5*t),-.44*t**2))
            rows.append(arc_points(c,.224-.129*t,0,tau,10,Y,Z))
        strip(rows,"oxide" if j%2==0 else "ivory")


def elevation(x,y):
    """Broad crescent ridges with a short lee face, on the curved home-world surface."""
    r = math.hypot(x,y)
    ridge = .81*y+.37*x+1.73*sin(.31*x-.16*y)+.64*sin(.42*y+.47*x)
    wave = .5+.5*sin(ridge+.58*sin(ridge-.63))
    secondary = .5+.5*sin(.35*x-.40*y+1.45*sin(.30*y))
    height = 1.49*wave + .91*secondary + .25*sin(x*.44+.27*y)
    # Dune coordinates are relative to DECK. Ease off the whole pad and
    # the world-space pier apron, including one terrain cell of extra margin.
    def smooth(t):
        t = min(1,max(0,t))
        return t*t*(3-2*t)
    left,right,far,near = APRON
    dx = max(left-x,0,x-right)
    dy = max(far-y-DECK.y,0,y+DECK.y-near)
    apron = smooth((r-RADIUS)/5.9)*smooth((math.hypot(dx,dy)-.75)/2.6)
    return -.268-r*r/109 + height*apron


def outcrop(p,size):
    # Continuous layered sandstone profiles, broad sloped crowns and irregular
    # bedding planes. No flat-shaded rocks or stacked low-sided cylinders.
    n = 10 if size >= 1 else 8
    radii = [rng.uniform(.79,1.17) for _ in range(n)]
    rows = []
    for h,width in [(-.68,.93),(.035,1),(.16,.79),(.22,.91),(.46,.82),(.54,.58),(.59,.23)]:
        row = []
        for k in range(n):
            a = k*tau/n
            r = radii[k]*width*rng.uniform(.88,1.09)
            row.append(p+size*V((r*cos(a)+.135*h,.7*r*sin(a),h+.129*cos(a)+.048*sin(3*a))))
        rows.append(row)
    strip(rows,"stone",wrap=True)
    emit(rows[-1],[tuple(range(n))],"stone",True)


def dunes(p):
    # Continuous indexed surface. A smooth normal fan at every join is critical
    # for grazing sunlight. Concentrate the radial samples near the viewing area.
    rows = []
    # Retain the near-field pitch. Spend fewer samples at the far horizon.
    for j in range(32):
        r = 4.56 + .398*j + .01728*j*j
        row = []
        for i in range(68):
            a = i*tau/68
            x,y = r*cos(a),r*sin(a)
            row.append(p+V((x,y,elevation(x,y))))
        rows.append(row)
    strip(rows,"sand",reverse=True,wrap=True)
    for angle,radius,size in [(.02,8,.88),(.53,10,1.46),(1.065,13,1.55),
                              (2.33,10.5,1.33),(2.83,7.4,.85),(3.84,11,1.55),
                              (4.05,8.9,.51),(5.48,8.1,1.19),(5.82,15,2.46)]:
        for k in range(2):
            x,y = radius*cos(angle)+size*k, radius*sin(angle)+.31*k
            outcrop(p+V((x,y,elevation(x,y)-.097)),size*(1-.47*k))


def harbor():
    section("Harbor")
    platform()
    boardwalk()
    # Keep the cloth and the masts below or beside the wing with room
    # for vertical take-off. The short port sock is visible below the spar.
    wind_vane(DECK+V((-3.99,-2.36,0)),.686)
    wind_vane(DECK+V((4.44,-1.18,0)),.96)
    first_terrain = len(groups["Harbor"])
    dunes(DECK)
    # Check whole face bounds before sand, rock and timber share a material.
    left,right,far,near = APRON
    highest = -math.inf
    for points, faces, *_ in groups["Harbor"][first_terrain:]:
        for face in faces:
            x,y,z = zip(*(points[i] for i in face))
            assert max(x)<-2.75 or min(x)>2.75 or max(y)<-2.55 or min(y)>2.55, "Terrain under ship"
            pad = min(math.hypot(px,py-DECK.y) for px,py in zip(x,y)) < RADIUS+.5
            if pad or (max(x)>=left and min(x)<=right and max(y)>=far and min(y)<=near):
                highest = max(highest,max(z))
    assert math.isfinite(highest) and highest <= DECK.z-.12-.12, "Terrain intersects planks"
    print(f"TERRAIN pad and pier clearance below timber {DECK.z-.12-highest:.3f} m")
