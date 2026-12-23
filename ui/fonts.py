from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont
for weight,name in [(580,'body'),(790,'bold'),(960,'brand')]:
    f=TTFont('ui/nunito.ttf')
    instantiateVariableFont(f,{'wght':weight},inplace=True)
    f.save(f'res/font/nunito_{name}.ttf')
