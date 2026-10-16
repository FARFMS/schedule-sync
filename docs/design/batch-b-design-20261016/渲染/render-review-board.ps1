param([Parameter(Mandatory=$true)][string]$InputJson,[Parameter(Mandatory=$true)][string]$OutputPng)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
$d=[System.IO.File]::ReadAllText($InputJson,[System.Text.Encoding]::UTF8) | ConvertFrom-Json
$families=@([System.Drawing.Text.InstalledFontCollection]::new().Families | ForEach-Object {$_.Name})
$family='Segoe UI'
foreach($candidate in @('Microsoft YaHei UI','Microsoft YaHei','SimHei','SimSun')){if($families -contains $candidate){$family=$candidate;break}}
$W=1440;$H=1940
$bmp=[System.Drawing.Bitmap]::new($W,$H,[System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
$g=[System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode=[System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$g.TextRenderingHint=[System.Drawing.Text.TextRenderingHint]::AntiAliasGridFit
$g.Clear([System.Drawing.ColorTranslator]::FromHtml($d.canvas))
$fonts=@{}
foreach($pair in @(@('title',38,1),@('sub',21,0),@('theme',29,1),@('h',25,1),@('body',20,0),@('button',20,1),@('small',17,0),@('course',20,1),@('meta',14,0),@('day',18,0),@('foot',20,0))){
 $fonts[$pair[0]]=[System.Drawing.Font]::new($family,[single]$pair[1],[System.Drawing.FontStyle]$pair[2],[System.Drawing.GraphicsUnit]::Pixel)
}
function C([string]$hex){return [System.Drawing.ColorTranslator]::FromHtml($hex)}
function Text([string]$str,[string]$key,[string]$hex,[single]$x,[single]$y){
 $b=[System.Drawing.SolidBrush]::new((C $hex));try{$g.DrawString($str,$fonts[$key],$b,$x,$y)}finally{$b.Dispose()}
}
function Center([string]$str,[string]$key,[string]$hex,[single]$x,[single]$y,[single]$w,[single]$h){
 $b=[System.Drawing.SolidBrush]::new((C $hex));$fmt=[System.Drawing.StringFormat]::new();$fmt.Alignment=[System.Drawing.StringAlignment]::Center;$fmt.LineAlignment=[System.Drawing.StringAlignment]::Center
 try{$g.DrawString($str,$fonts[$key],$b,[System.Drawing.RectangleF]::new($x,$y,$w,$h),$fmt)}finally{$b.Dispose();$fmt.Dispose()}
}
function PathRound([single]$x,[single]$y,[single]$w,[single]$h,[single]$r){
 $p=[System.Drawing.Drawing2D.GraphicsPath]::new();$diam=2*$r
 $p.AddArc($x,$y,$diam,$diam,180,90);$p.AddArc($x+$w-$diam,$y,$diam,$diam,270,90);$p.AddArc($x+$w-$diam,$y+$h-$diam,$diam,$diam,0,90);$p.AddArc($x,$y+$h-$diam,$diam,$diam,90,90);$p.CloseFigure();return $p
}
function Box([single]$x,[single]$y,[single]$w,[single]$h,[single]$r,[string]$fill,[string]$edge='',[single]$stroke=1){
 $p=PathRound $x $y $w $h $r;$b=[System.Drawing.SolidBrush]::new((C $fill))
 try{$g.FillPath($b,$p);if($edge){$pen=[System.Drawing.Pen]::new((C $edge),$stroke);try{$g.DrawPath($pen,$p)}finally{$pen.Dispose()}}}finally{$p.Dispose();$b.Dispose()}
}
function Line([single]$x1,[single]$y1,[single]$x2,[single]$y2,[string]$hex,[single]$stroke=1){
 $p=[System.Drawing.Pen]::new((C $hex),$stroke);try{$g.DrawLine($p,$x1,$y1,$x2,$y2)}finally{$p.Dispose()}
}
function Dot([single]$x,[single]$y,[single]$size,[string]$hex){$b=[System.Drawing.SolidBrush]::new((C $hex));try{$g.FillEllipse($b,$x,$y,$size,$size)}finally{$b.Dispose()}}
function RangeBox([single]$x,[single]$y,[single]$w,[single]$h,[single]$r,$mode){
 if($mode.range_outer){
  Box $x $y $w $h $r $mode.drag_fill $mode.range_outer 2
  $p=PathRound ($x+1) ($y+1) ($w-2) ($h-2) ($r-1);$pen=[System.Drawing.Pen]::new((C $mode.range_inner),1)
  try{$g.DrawPath($pen,$p)}finally{$pen.Dispose();$p.Dispose()}
 }else{Box $x $y $w $h $r $mode.drag_fill $mode.range_inner 1}
}
$gridCards=0;$boundaryCards=0;$buttons=0;$mi=0
try{
 Text $d.title 'title' $d.ink 40 24
 Text $d.subtitle 'sub' $d.subInk 42 84
 foreach($m in $d.modes){
  $x=40+700*$mi;$t=$m.tokens;$inside=$x+28;$width=604
  Box $x 142 660 1674 24 $t.bgPage $t.divider 1
  Text $m.label 'theme' $t.textPrimary $inside 165
  Text $m.description 'small' $t.textSecondary $inside 208
  for($j=0;$j -lt 5;$j++){Box ($inside+123*$j) 247 110 18 8 $m.original_five[$j]}
  Text $d.labels.schedule 'h' $t.textPrimary $inside 294
  Text $d.labels.example 'small' $t.textSecondary ($inside+194) 302
  Box ($inside+480) 294 120 32 14 $t.bgCell
  Center $d.labels.unpaired 'small' $t.textSecondary ($inside+480) 294 120 32
  $cw=($width-6*9)/7
  for($j=0;$j -lt 7;$j++){
   $cx=$inside+$j*($cw+9)
   $color=if($j -eq 3){$t.infoText}else{$t.textSecondary}
   Center $d.labels.days[$j] 'day' $color $cx 347 $cw 30
  }
  for($j=0;$j -lt 14;$j++){
   $col=$j%7;$row=[Math]::Floor($j/7);$cx=$inside+$col*($cw+9);$cy=389+$row*109
   if($j -lt 8){
    $c=$m.courses[$j];$edge=if($c.needs_edge){$c.title}else{''}
    Box $cx $cy $cw 97 8 $c.background $edge 1
    Center $c.sample_name 'course' $c.title $cx ($cy+18) $cw 30
    Center $c.sample_meta 'meta' $c.meta $cx ($cy+56) $cw 24
    if($j -eq 3){Line ($cx+2) ($cy+85) ($cx+$cw-2) ($cy+85) $m.casing 4;Line ($cx+2) ($cy+85) ($cx+$cw-2) ($cy+85) $t.nowLine 2}
    $gridCards++
   }elseif($j -eq 10){RangeBox $cx $cy $cw 97 8 $m}
   else{Box $cx $cy $cw 97 8 $t.bgCell}
  }
  $tabW=$width/3
  for($j=0;$j -lt 3;$j++){
   $tx=$inside+$j*$tabW
   if($j -eq 0){Box ($tx+6) 628 ($tabW-12) 46 14 $m.tab_fill $t.infoText 2;Center $d.labels.tabs[$j] 'button' $t.infoText $tx 628 $tabW 46}
   else{Center $d.labels.tabs[$j] 'body' $t.textSecondary $tx 628 $tabW 46}
  }
  Text $d.labels.controls 'h' $t.textPrimary $inside 719
  $bw=($width-24)/3
  for($j=0;$j -lt 3;$j++){
   $bx=$inside+$j*($bw+12);$b=$m.buttons[$j]
   Box $bx 768 $bw 54 14 $b.fill $b.edge 1
   Center $b.label 'button' $b.text $bx 768 $bw 54;$buttons++
  }
  $chW=($width-30)/4
  for($j=0;$j -lt 4;$j++){
   $b=$m.badges[$j];$bx=$inside+$j*($chW+10)
   Box $bx 845 $chW 40 14 $b.fill
   Center $b.label 'small' $b.text $bx 845 $chW 40
  }
  Box $inside 915 $width 68 14 $t.bgCard $m.field_border 2
  Text $d.labels.field 'small' $t.infoText ($inside+16) 923
  Text $d.labels.fieldValue 'body' $t.textPrimary ($inside+16) 948
  Box $inside 1000 $width 62 14 $t.bgCard $t.error 1.5
  Text $d.labels.placeholder 'body' $t.textSecondary ($inside+16) 1018
  Text $d.labels.validation 'small' $t.errorText ($inside+2) 1071
  Text $d.labels.activation 'body' $t.textPrimary $inside 1124
  Box ($inside+350) 1123 68 34 17 $t.activeFill $t.activeText 1
  Dot ($inside+387) 1127 26 $t.activeOn
  Box ($inside+438) 1123 68 34 17 $t.bgCell $t.outline 1
  Dot ($inside+443) 1127 26 $t.outline
  Box ($inside+540) 1126 26 26 4 $t.activeFill $t.activeText 1
  Line ($inside+545) 1139 ($inside+551) 1145 $t.activeOn 2.6
  Line ($inside+551) 1145 ($inside+562) 1132 $t.activeOn 2.6
  Text $d.labels.modal 'h' $t.textPrimary $inside 1205
  Text $d.labels.dialogHint 'small' $t.textSecondary ($inside+205) 1211
  Box $inside 1253 $width 198 20 $t.bgCell $t.outline 1
  Text $d.labels.deleteTitle 'h' $t.textPrimary ($inside+22) 1276
  Center $d.labels.cancel 'body' $t.infoText ($inside+300) 1371 116 48
  Box ($inside+436) 1371 144 48 14 $t.error
  Center $d.labels.deleteAction 'button' $t.errorOn ($inside+436) 1371 144 48
  Text $d.labels.boundaries 'h' $t.textPrimary $inside 1498
  $tw=($width-18)/2
  RangeBox $inside 1548 $tw 100 14 $m
  Center $d.labels.drag 'body' $t.textPrimary $inside 1548 $tw 100
  $bc=$m.boundary_course
  Box ($inside+$tw+18) 1548 $tw 100 8 $bc.background $bc.title 1
  Center $d.labels.courseBoundary 'body' $bc.title ($inside+$tw+18) 1548 $tw 100
  $boundaryCards++
  Text $d.labels.sameSystem 'small' $t.textSecondary $inside 1681
  Text $d.labels.reference 'small' $t.textSecondary $inside 1712
  Text $m.palette_note 'small' $t.textSecondary $inside 1743
  $mi++
 }
 Text $d.footer[0] 'foot' $d.subInk 42 1845
 Text $d.footer[1] 'foot' $d.subInk 42 1880
 $bmp.Save($OutputPng,[System.Drawing.Imaging.ImageFormat]::Png)
 $splitPaths=@()
 for($si=0;$si -lt 2;$si++){
  $sm=$d.modes[$si];$one=[System.Drawing.Bitmap]::new(740,1840);$gg=[System.Drawing.Graphics]::FromImage($one)
  $gg.Clear((C $sm.tokens.bgPage));$gg.TextRenderingHint=[System.Drawing.Text.TextRenderingHint]::AntiAliasGridFit
  $brush=[System.Drawing.SolidBrush]::new((C $sm.tokens.textPrimary))
  $subbrush=[System.Drawing.SolidBrush]::new((C $sm.tokens.textSecondary))
  try{
   $gg.DrawString($d.title,$fonts['h'],$brush,40,16)
   $clip=PathRound 40 70 660 1674 24
   $gg.SetClip($clip)
   $gg.DrawImage($bmp,[System.Drawing.Rectangle]::new(40,70,660,1674),[System.Drawing.Rectangle]::new((40+700*$si),142,660,1674),[System.Drawing.GraphicsUnit]::Pixel)
   $gg.ResetClip();$clip.Dispose()
   $gg.DrawString($d.split_footer[0],$fonts['meta'],$subbrush,40,1761)
   $gg.DrawString($d.split_footer[1],$fonts['meta'],$subbrush,40,1787)
   $name=if($si -eq 0){'review-light.png'}else{'review-dark.png'}
   $sp=[System.IO.Path]::Combine([System.IO.Path]::GetDirectoryName($OutputPng),$name)
   $one.Save($sp,[System.Drawing.Imaging.ImageFormat]::Png);$splitPaths+=$sp
  }finally{$brush.Dispose();$subbrush.Dispose();$gg.Dispose();$one.Dispose()}
 }

 [PSCustomObject]@{status='rendered_design_review_sample';path=$OutputPng;width=$W;height=$H;theme_panels=$mi;main_course_cells=$gridCards;boundary_course_examples=$boundaryCards;buttons=$buttons;font=$family;not_app_screenshot=$true;split_paths=$splitPaths}|ConvertTo-Json -Compress
}finally{foreach($f in $fonts.Values){$f.Dispose()};$g.Dispose();$bmp.Dispose()}
