"""Generate the small set of legacy rendering symbols used by the agent.
Run from the repo root after downloading the files listed in mappings.sha256 to target/compat.
"""
import hashlib
import json
from pathlib import Path
import re
import zipfile

root = Path(__file__).parent
cache = root.parent / 'target/compat'


def forge(version):
    with zipfile.ZipFile(cache / (version + '.mcp.zip')) as z:
        data = z.read(next(n for n in z.namelist() if re.search('joined.t?srg$', n)))
    classes, fields, methods = {}, {}, {}
    for line in data.decode().splitlines():
        p = line.split()
        if not p or line.startswith('\t\t') or p[0] in ('tsrg2', 'PK:'):
            continue
        if p[0] == 'CL:':
            classes[p[1]] = p[2]
        elif p[0] in ('FD:', 'MD:'):
            c, n = p[1].rsplit('/',1)
            if p[0] == 'FD:':
                fields[c, n] = p[2].split('/')[-1]
            else:
                methods[c, n, p[2]] = p[3].split('/')[-1]
        elif not line.startswith('\t'):
            c = p[0]
            classes[c] = p[1]
        elif p[1].startswith('('):
            methods[c, p[0], p[1]] = p[2]
        else:
            fields[c, p[0]] = p[1]
    return classes, fields, methods


def intermediary(version):
    with zipfile.ZipFile(cache / (version + '.inter.jar')) as z:
        data = z.read('mappings/mappings.tiny')
    classes, fields, methods = {}, {}, {}
    for line in data.decode().splitlines():
        p = line.split('\t')
        if p[0] == 'c':
            c = p[1]
            classes[c] = p[2]
        elif p[1] == 'f':
            fields[c, p[3]] = p[4]
        elif p[1] == 'm':
            methods[c, p[3], p[2]] = p[4]
    return classes, fields, methods


def bindings(version):
    _, minor, patch = (list(map(int,version.split('.'))) + [0])[:3]
    srg = forge(version)
    tiny = intermediary(version) if minor >= 14 else ({}, {}, {})
    symbols = [dict() for _ in range(4)]
    def bind(key, index, token, human, owner=None):
        source = srg if minor < 15 else tiny
        matches = [k for k,v in source[index].items() if v == token and (not owner or k[0] == symbols[0][owner])]
        if not matches:
            raise ValueError((version,key,token))
        k = matches[0]
        short = k if index == 0 else k[1]
        names = [short, tiny[index].get(k,short), srg[index].get(k,short), human]
        if index == 0 and minor >= 17:
            names[2] = human
        for row,name in zip(symbols,names):
            row[key] = name
    def cls(key, id, human):
        bind(key,0,'net/minecraft/class_'+str(id),human.replace('.','/'))
    def method(key,id,name=None):
        bind(key,2,'method_'+str(id),name or key)
    def field(key,id,name=None):
        bind(key,1,'field_'+str(id),name or key)
    if minor < 15:
        for key,token in dict(renderer='field_77045_g',humanoid='field_78116_c',part='field_78800_c',
                              minecraft='field_71439_g',items='field_185160_cR').items():
            bind(key,0,next(srg[0][c] for (c,n),t in srg[1].items() if t==token),None)
        for key,name in dict(player='AbstractClientPlayer(Entity)?',slot='(EntityEquipmentSlot|EquipmentSlotType)',
                             living='(EntityLivingBase|LivingEntity)',entity='Entity',stack='ItemStack',
                             human='(EntityPlayer|PlayerEntity)').items():
            bind(key,0,next(t for t in srg[0].values() if re.search('/'+name+'$',t)),None)
        for key,token in dict(model='77045_g',head='78116_c',body='78115_e',armR='178723_h',armL='178724_i',
                              legR='178721_j',legL='178722_k',elytra='185160_cR',self='71439_g',world='71441_e',
                              x='78800_c',y='78797_d',z='78798_e',rx='78795_f',ry='78796_g',rz='78808_h',
                              visible='78806_j').items():
            field(key,token)
        for key,token in dict(instance='71410_x',invisible='82150_aj',spectator='175149_v',flying='184613_cA',
                              profile='146103_bH',equipment='184582_a',empty='190926_b',item='77973_b',
                              distance='70068_e').items():
            owner=dict(equipment='living',spectator='human',profile='human').get(key)
            bind(key,2,'func_'+token,None,owner)
        for key in ['HEAD','CHEST','FEET','LEGS']:
            bind(key,1,key,None,'slot')
        bind('capeLayer',0,next(t for t in srg[0].values() if t.endswith(('/LayerCape','/CapeLayer'))),None)
        bind('pop',2,'func_179121_F' if minor<14 else 'popMatrix',None)
        bind('render',2,'func_76986_a',None,'renderer')
        if minor == 14:
            symbols[1].update(render="method_4054", spectator="method_7325")
    else:
        state = (minor,patch) >= (21,2)
        submit = (minor,patch) >= (21,9)
        latest = (minor,patch) >= (21,11)
        client = 'net.minecraft.client.'
        world = 'net.minecraft.world.'
        cls('capeLayer',972,client+'renderer.entity.layers.CapeLayer')
        cls('renderer',922,client+'renderer.entity.LivingEntityRenderer')
        cls('humanoid',572,client+'model.HumanoidModel')
        cls('part',630,client+'model.geom.ModelPart')
        cls('cube','630$class_628',client+'model.geom.ModelPart$Cube')
        cls('minecraft',310,client+'Minecraft')
        cls('items',1802,world+'item.Items')
        cls('player',742,client+'player.AbstractClientPlayer')
        cls('slot',1304,world+'entity.EquipmentSlot')
        cls('human',1657,world+'entity.player.Player')
        cls('living',1309,world+'entity.LivingEntity')
        cls('entity',1297,world+'entity.Entity')
        cls('stack',1799,world+'item.ItemStack')
        cls('direction',2350,'net.minecraft.core.Direction')
        cls('pose',4587,'com.mojang.blaze3d.vertex.PoseStack')
        cls('image',1011,'com.mojang.blaze3d.platform.NativeImage')
        cls('dynamic',1043,client+'renderer.texture.DynamicTexture')
        cls('textures',1060,client+'renderer.texture.TextureManager')
        cls('abstractTexture',1044,client+'renderer.texture.AbstractTexture')
        cls('resource',2960,'net.minecraft.resources.'+('Identifier' if latest else 'ResourceLocation'))
        cls('types',12249 if latest else 1921,client+'renderer.'+('rendertype.RenderTypes' if latest else 'RenderType'))
        for key,id in dict(model=4737,head=3398,body=3391,armR=3401,armL=27433 if minor>=17 else 3390,
                           legR=3392,legL=3397,elytra=8833,self=1724,world=1687,x=3657,y=3656,z=3655,
                           rx=3654,ry=3675,rz=3674,visible=3665,HEAD=6169,CHEST=6174,FEET=6166,LEGS=6172).items():
            field(key,id,dict(armR='rightArm',armL='leftArm',legL='leftLeg',legR='rightLeg',elytra='ELYTRA',
                              self='player',world='level',rx='xRot',ry='yRot',rz='zRot').get(key))
        if minor < 17:
            field('cubes',3663)
        for key,id,name in [('render',4054,'submit' if submit else 'render'),('instance',1551,'getInstance'),
                            ('invisible',5767,'isInvisible'),('spectator',7325,'isSpectator'),('flying',6128,'isFallFlying'),
                            ('profile',7334,'getGameProfile'),('equipment',6118,'getItemBySlot'),('empty',7960,'isEmpty'),
                            ('item',7909,'getItem'),('distance',5858,'distanceToSqr'),('push',22903,'pushPose'),
                            ('pop',22909,'popPose'),('translate',22904,None),('transform',22703,'translateAndRotate'),
                            ('manager',1531,'getTextureManager'),('register',4616,None),('release',4615,None),
                            ('read',4309,None),('cutout',75990 if latest else 23576,'entityCutout')]:
            method(key,id,name)
        if (minor,patch)>=(21,0):
            method('identifier',60655,'fromNamespaceAndPath')
        if state:
            cls('state',10042,client+'renderer.entity.state.LivingEntityRenderState')
            cls('baseModel',3879,client+'model.Model')
            method('extract',62355,'extractRenderState')
            method('root',63512)
            cls('playerState',10055,client+'renderer.entity.state.'+('AvatarRenderState' if submit else 'PlayerRenderState'))
        if submit:
            cls('collector',11785,client+'renderer.OrderedSubmitNodeCollector')
            cls('renderState',10017,client+'renderer.entity.state.EntityRenderState')
            field('light',61820,'lightCoords')
            method('submit',73494,'submitModelPart')
            method("animate",2819,"setupAnim")
        else:
            cls('consumer',4588,'com.mojang.blaze3d.vertex.VertexConsumer')
            cls('buffer',4597,client+'renderer.MultiBufferSource')
            method('draw',22699,'render')
            for i,row in enumerate(symbols):
                row['getBuffer'] = next((v for (c,n,d),v in srg[2].items() if n=='getBuffer' and c==symbols[0]['buffer']), 'getBuffer') if i==2 else 'getBuffer'
    return {k:v for k,v in zip(('vanilla','fabric','forge','named'),symbols)
            if (k!='named' or minor>=17) and (k!='fabric' or minor>=14)}


if __name__ == '__main__':
    for line in (root / 'mappings.sha256').read_text().splitlines():
        sha,name = line.split()
        if hashlib.sha256((cache / name).read_bytes()).hexdigest()!=sha:
            raise ValueError(name)
    rows = {}
    for v in json.loads((root / 'clients.json').read_text()):
        for ns,symbols in bindings(v).items():
            row=' '.join(k+'='+t for k,t in symbols.items())
            rows.setdefault(row,[]).append(v+'/'+ns)
    (root/'bindings.txt').write_text(''.join(','.join(keys)+' '+row+'\n' for row,keys in rows.items()))
