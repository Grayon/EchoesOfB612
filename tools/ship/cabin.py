"""Compact pressure cell, retracting bucket and rodless instrument rail."""
from mesh import *
from hull import PORT, sill_ring


OLED = V((0,.84,-.475))
CROSS = V((0,.68,-.645))


def pressure_cell():
    # Taper the pressure liner into the aft cap. Each gore has its own reveal.
    aft = -1.27
    stations = [(.08,1.365),(-.32,1.30),(-.78,1.084),(aft,.979)]
    for (f,r), (b,t) in zip(stations, stations[1:]):
        for j in range(11):
            a = -.693+(pi+1.386)*j/11
            strip([arc_points((0,y,-.14),radius,a,a+.405,4,X,Z)
                   for y,radius in [(f,r),(b,t)]], "charcoal" if j%3 else "iron",reverse=True)
        hoop((0,f,-.14),-Y,r-.012,.041,"iron",30,4,angle=(-.70,pi+.70))
        hoop((0,f+.02,-.14),-Y,r-.046,.011,"brass",30,4,angle=(-.70,pi+.70))
        for j in range(12):
            a = -.67+(pi+1.34)*j/11
            p = V((0,f+.028,-.14)) + (X*cos(a)+Z*sin(a))*(r-.017)
            tube(p,p+.021*Y,.016,"aluminium",5)
    # Rear pressure bulkhead behind the sliding bucket.
    drum((0,aft,-.10),Y,.982,.055,"charcoal",40)
    hoop((0,aft+.035,-.10),Y,.946,.034,"copper",42,6)
    drum((0,aft+.045,.114),Y,.413,.054,"iron",32)
    hoop((0,aft+.088,.114),Y,.352,.025,"brass",32,5)
    rivets((0,aft+.076,.114),Y,.30,12,.014,"charcoal")
    drum((0,aft+.083,.114),Y,.225,.04,"charcoal",24)
    box((0,aft+.120,.117),(.574,.029,.114),"copper",.011)
    lettering("THE DESERT",(0,aft+.138,.119),.082,"ivory",(pi/2,0,pi))
    for s in (-1,1):
        # Curved wheel-well covers isolate the four pressure tanks from the cabin.
        for sign in (-1,1):
            angle = sign*(.55 if sign>0 else .405)
            t = Matrix.Rotation(-s*angle,3,'Y')
            p = V((s*.823,-.895,-.14+sign*(.51 if sign>0 else .354)))
            box(p,(.118,.516,.457),"charcoal",.044,t)
            box(p-t@(s*.067*X),(.027,.308,.249),"iron",.012,t)
            for k in range(4):
                box(p+t@V((-s*.083,.0,(k-1.5)*.047)),(.014,.222,.017),"graphite",rot=t)
        for y,r in [(-.121,1.277),(-.551,1.145),(-.95,1.007)]:
            rot = Matrix.Rotation(s*.48,3,'Y') @ Matrix.Rotation(.21,3,'X')
            p = V((s*.466*r,y,-.14+r*.877))
            box(p,(.182,.32,.058),"brass",0,rot)
            for j in (-1,1):
                box(p+rot@V((j*.033,0,-.032)),(.045,.263,.012),"lamplight",rot=rot)
        for z in (.40,-.34):
            swept([(s*1.22,.04,z),(s*1.16,-.42,z),(s*.975,-.94,z),
                   (s*.775,-1.05,z),(s*.66,-1.1,z*.86)],.024,"copper",7)
        for side in (True,False):
            c = V((s*1.136,-.51,-.035) if side else (s*.603,-1.058,-.015))
            rot = Matrix.Rotation(s*(1.30 if side else .14),3,'Z')
            def panel(x,y,z,w,d,h,mat,e=0):
                box(c+rot@V((x,y,z)),(w,d,h),mat,e,rot)
            panel(0,0,0,.348,.107,.828,"iron",.025)
            for k in range(3):
                z = -.251+.246*k
                panel(0,.057,z,.305,.036,.21,"brass")
                panel(0,.076,z,.267,.016,.176,"graphite")
                for i in range(4):
                    for j in range(3):
                        inlay(c+rot@V(((i-1.5)*.057,.087,z+.045*(j-1))),.037,.026,
                              "lamplight" if (i+2*j+k)%5 in (0,1) else "copper",
                              rot@Matrix.Rotation(pi/2,3,'X'))


def deck_and_port():
    # One solid annulus from the sight to the pressure shell, including the
    # entire aft floor. The top skin meets the fairing at the common sill.
    outer = list(sill_ring())
    inner = [PORT+(v-PORT).normalized()*.452-.006*Z for v in outer]
    strip([outer,inner],"iron",False,wrap=True)
    # A sloping fixed shoe supports the carriage throughout its aft/down stroke.
    shoe = [(-.40,-1.046),(-.025,-1.046),(-.025,-.849),(-.40,-1.042)]
    rows = [[(x,y,z) for y,z in shoe] for x in (-.108,.108)]
    strip(rows,"charcoal",False,wrap=True)
    for i in (0,1):
        emit(rows[i],[(0,1,2,3) if i else (3,2,1,0)],"iron")
    for s in (-1,1):
        for j in range(6):
            y = -.162-.185*j
            p = V((s*.418,y,-1.045))
            tube(p,p+.008*Z,.012,"aluminium",6,.009)
        box((s*.465,-.644,-1.041),(.010,1.108,.006),"charcoal")
    # Rolled shoulder surrounds a true hole. No window polygon or transparent decal.
    lathe(PORT,Z,[(-.207,.48),(-.083,.489),(.006,.476),(.021,.459),
                  (.021,.415),(.009,.402),(-.017,.402),(-.207,.46)],"iron",56,True,True)
    hoop(PORT+.022*Z,Z,.445,.011,"brass",64,6)
    hoop(PORT+.009*Z,Z,.409,.006,"ice",64,5)
    rivets(PORT+.021*Z,Z,.468,28,.008,"aluminium")
    for j in range(32):
        a = j*tau/32
        v = X*cos(a)+Y*sin(a)
        inlay(PORT+.427*v+.023*Z,.021 if not j%4 else .009,.004,
            "lamplight" if not j%4 else "brass",rot=Matrix.Rotation(a,3,'Z'))
    for s in (-1,1):
        # Removable covers at either side of the landing sight.
        center = V((s*.582,.791,-1.043))
        box(center,(.269,.183,.024),"charcoal",.009)
        box(center+Z*.013,(.225,.14,.009),"iron",.004)
        for side in (-1,1):
            for far in (-1,1):
                stud = center+V((side*.094,far*.054,.017))
                tube(stud,stud+.004*Z,.008,"brass",6)
        rot = Matrix.Rotation(.36,3,"X")
        p = V((s*.561,.515,-.984))
        box(p,(.157,.302,.046),"rubber",.014,rot)
        for j in range(6):
            box(p+rot@V((0,(j-2.5)*.044,.026)),(.132,.015,.008),"aluminium",rot=rot)


def pilot():
    section("Pilot")
    # Low, cantilevered pan keeps the full vertical projection of the port clear.
    p = V((0,-.159,-.822))
    drum(p,Z,.126,.059,"iron",20)
    drum(p+.038*Z,Z,.104,.054,"aluminium",16)
    hoop(p+.019*Z,Z,.124,.010,"brass",16,5)
    box((0,-.155,-.739),(.586,.296,.101),"charcoal",.032)
    box((0,-.156,-.672),(.548,.298,.104),"leather",.042)
    for j in range(5):
        box((0,-.268+j*.055,-.627),(.416,.054,.047),"leather",.021)
    # Fluted lumbar cushion on a curved iron pan. Top edge stays below z=-.14.
    heights = [(-.677,-.315,.273),(-.532,-.337,.298),(-.39,-.379,.289),
               (-.238,-.409,.265),(-.196,-.407,.226),(-.166,-.394,.173)]
    rows = [[(x*w,y+.052*x*x,z) for x in (-1,-.85,-.6,0,.6,.85,1)]
            for z,y,w in heights]
    strip(rows,"iron")
    strip([[V(p)+.026*Y for p in row] for row in rows],"leather",reverse=True)
    for j in range(6):
        z = -.565+j*.07
        w = .216-.018*(j/5)**3
        y = -.304-.016*j
        section_rows = []
        for k in range(9):
            x = k/4-1
            section_rows.append([(w*x,y+.073*x*x+dy,z+dz)
                                 for dy,dz in [(0,-.034),(.024,-.028),(.033,0),
                                               (.024,.029),(0,.034),(-.023,.026),(-.023,-.03),(0,-.034)]])
        strip(section_rows,"leather")
    for s in (-1,1):
        beam((s*.106,-.21,-.819),(s*.212,-.352,-.677),.062,.062,"iron",.011)
        drum((s*.202,-.30,-.742),X,.049,.089,"brass",10)
        rim = [(s*w,y+.052,z) for z,y,w in heights]
        cable(rim,.022,"brass",8)
        cable([(s*(w-.039),y+.079,z) for z,y,w in heights[:-1]],.043,"leather",9)
        swept([(s*.235,-.035,-.641),(s*.263,-.13,-.606),
               (s*.26,-.26,-.558),(s*.253,-.30,-.438)],.042,"leather",9)
        beam((s*.276,-.027,-.677),(s*.276,-.272,-.618),.042,.067,"brass",.013)
        drum((s*.291,-.271,-.615),X,.067,.05,"iron",14)
        drum((s*.321,-.271,-.615),X,.034,.012,"brass",8)
        for j in range(10):
            z = -.539+j*.034
            inlay((s*.181,-.218-j*.008,z),.003,.018,"canvas",Matrix.Rotation(pi/2,3,"X"))
    cable([(-.18,-.391,-.154),(0,-.402,-.153),(.18,-.391,-.154)],.01,"leather",7)


def dial(s):
    # The needle hub belongs to the live instrument. Its origin is the centre
    # of this face, which is slightly recessed behind the moving hand.
    center = V((s*.34,.66,-.648))
    rot = Matrix.Rotation(-.26,3,'X')
    normal = rot@(-Y)
    drum(center-.031*normal,normal,.092,.049,"iron",32)
    hoop(center-.006*normal,normal,.077,.009,"brass",36,6)
    drum(center-.011*normal,normal,.069,.008,"graphite",32)
    for j in range(27):
        a = (j/26-.5)*1.52*pi
        face = rot@Matrix.Rotation(a,3,'Y')
        inlay(center+face@V((0,.005,.054)),.0028,.012 if j%3==1 else .006,
              "ivory" if j<24 else "oxide",face@Matrix.Rotation(pi/2,3,"X"))
    lettering("M/S" if s<0 else "ALT",center+rot@V((0,.004,-.025)),.018,
              "ivory",(pi/2-.26,0,0))
    drum(center,normal,.009,.012,"brass",12)


def instruments():
    # Back wall leaves a 12 cm clear volume for the moving six-axis cross.
    rot = Matrix.Rotation(-.52,3,'X')
    box(CROSS+rot@V((0,.095,0)),(.367,.058,.21),"charcoal",.021,rot)
    box(CROSS+rot@V((0,.063,0)),(.284,.015,.174),"graphite",.006,rot)
    hoop(CROSS+.052*(rot@Y),rot@Y,.079,.005,"brass",32,5)
    for j in (-1,1):
        box(CROSS+rot@V((0,.024,j*.102)),(.316,.093,.024),"iron",.007,rot)
    for s in (-1,1):
        for a in (0,pi/2):
            frame = rot@Matrix.Rotation(a,3,'Y')
            for j in range(6):
                inlay(CROSS+frame@V((s*(.02+j*.008),.051,0)),.004,.016,
                      "lamplight",frame@Matrix.Rotation(pi/2,3,"X"))
        box(CROSS+rot@V((s*.16,.018,0)),(.054,.137,.212),"iron",.013,rot)
        box(CROSS+rot@V((s*.136,-.015,0)),(.012,.067,.156),"brass",.004,rot)
        for j in (-1,1):
            p = CROSS+rot@V((s*.158,-.051,j*.075))
            tube(p,p-rot@Y*.007,.009,"brass",6)
        dial(s)
    # OLED is a runtime attachment. The physical surround slopes back below -26 degrees.
    box(OLED+rot@V((0,.023,-.009)),(.62,.042,.071),"charcoal",.011,rot)
    box(OLED+rot@V((0,.005,0)),(.574,.007,.046),"graphite",.003,rot)
    box((0,.832,-.549),(.535,.086,.063),"charcoal",.012,rot)
    for s in (-1,1):
        tube(OLED+rot@V((s*.298,.005,-.006)),OLED+rot@V((s*.298,-.003,-.006)),
             .005,"brass",6)
        beam((s*.245,.804,-.611),OLED+V((s*.246,.019,-.026)),.044,.043,"brass",.006)


def console_wing(s):
    # Formed cheek plates merge into a horseshoe with a dropped centre.
    box((s*.34,.787,-.662),(.332,.192,.21),"charcoal",.026,Matrix.Rotation(-.26,3,'X'))
    rot = Matrix.Rotation(-s*.60,3,'Z')@Matrix.Rotation(-.80,3,'X')
    c = V((s*.602,.56,-.648))
    def panel(x,y,z,w,d,h,mat,e=0):
        box(c+rot@V((s*x,y,z)),(w,d,h),mat,e,rot)
    panel(0,.066,0,.398,.165,.222,"charcoal",.023)
    panel(0,-.021,0,.371,.022,.202,"iron",.009)
    panel(.012,-.037,0,.282,.013,.157,"brass",.004)
    panel(.012,-.045,0,.245,.009,.126,"charcoal",.003)
    for x in (-.154,.163):
        for z in (-.074,.074):
            q = c+rot@V((s*x,-.032,z))
            tube(q,q-rot@Y*.009,.009,"aluminium",6,.007)
    for i in range(5):
        x = i*.048-.086
        panel(x,-.053,.029,.036,.012,.036,"rubber")
        panel(x,-.062,.029,.025,.009,.019,["lamplight","lamplight","copper","ice","brass"][i])
        q = c+rot@V((s*x,-.047,-.03))
        tube(q,q-rot@Y*.009,.016,"brass",10)
        tube(q-rot@Y*.009,q-rot@Y*.022,.009,"aluminium",8,.007)
    box((s*.342,.747,-.778),(.261,.086,.092),"iron",.013)
    for i in range(10):
        box((s*(.25+.02*i),.699,-.779),(.011,.013,.054),"graphite")
    for k in range(3):
        box((s*(.207+.019*k),.66,-.629),(.012,.018,.029),"lamplight" if k==1 else "brass",
            rot=Matrix.Rotation(-.26,3,'X'))
    beam((s*.628,.59,-.694),(s*.607,.52,-1.04),.091,.106,"iron",.012)
    beam((s*.778,.334,-.694),(s*.811,.241,-1.039),.083,.089,"charcoal",.014)
    # A padded coaming built from section curves, with raised piping and saddle stitches.
    def rail_point(t):
        return V((s*(.64+.063*cos(t*2.53)), -.263+t*.703, -.58-.045*t+.018*sin(pi*t)))
    for mat, profile in [
        ("charcoal",[(-.139,-.17),(-.139,-.023),(-.12,-.004),(.117,-.004),(.142,-.026),
                     (.142,-.182),(-.139,-.17)]),
        ("leather",[(-.106,-.008),(-.106,.021),(-.091,.037),(-.046,.046),(.046,.046),
                    (.091,.037),(.106,.021),(.106,-.008),(-.106,-.008)])]:
        rows = [[rail_point(j/12)+s*x*X+z*Z for x,z in profile] for j in range(13)]
        strip(rows,mat,mat=="leather",reverse=s<0)
        for j in (0,-1):
            face = tuple(range(len(profile)-1))
            emit(rows[j][:-1],[face if (s>0)==(j<0) else face[::-1]],mat)
    for side in (-1,1):
        cable([rail_point(j/12)+s*side*.113*X-.003*Z for j in range(13)],.009,"brass",6)
        for j in range(28):
            inlay(rail_point((j+.5)/28)+s*side*.081*X+.041*Z,.0025,.013,"canvas")
    for k in range(2):
        points = [(s*x,y,z-k*.038) for x,y,z in [(.887,-.394,-.566),(.937,.162,-.575),
                  (.868,.49,-.579),(.679,.716,-.545),(.42,.884,-.538),(.19,.894,-.556)]]
        swept(points,.015,"copper" if not k else "brass",8,4)
    for x,y,z in [(.912,.013,-.589),(.872,.458,-.595),(.53,.819,-.57)]:
        box((s*x,y,z),(.044,.048,.091),"iron",.008)


def cabin():
    section("Cabin")
    pressure_cell()
    deck_and_port()
    pilot()
    section("Rail")
    instruments()
    for s in (-1,1):
        console_wing(s)
