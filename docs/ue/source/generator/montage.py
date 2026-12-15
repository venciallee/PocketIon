import sys
from PIL import Image
out=sys.argv[1]; files=sys.argv[2:]
ims=[Image.open(f) for f in files]
cols=min(len(ims),6); h=max(i.size[1] for i in ims); w=max(i.size[0] for i in ims)
rows=(len(ims)+cols-1)//cols
sheet=Image.new('RGB',(cols*(w+10),rows*(h+10)),'#444')
for k,im in enumerate(ims):
    sheet.paste(im,((k%cols)*(w+10),(k//cols)*(h+10)))
sheet.thumbnail((2400,2400)); sheet.save(out)
