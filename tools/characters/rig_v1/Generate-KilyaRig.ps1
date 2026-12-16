param(
  [Parameter(Mandatory=$true)][string]$ReferenceRoot,
  [Parameter(Mandatory=$true)][string]$OutputRoot,
  [switch]$TestOnly
)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
Add-Type -Path (Join-Path $PSScriptRoot 'KilyaRig.cs')

$W=2048; $H=1536
New-Item -ItemType Directory -Path $OutputRoot -Force | Out-Null
$records=[System.Collections.Generic.List[object]]::new()
$rigs=@(
    @{gender='kadin';view='yan';source='kadin-yandan-dik.png';pivotX=580.0;pivotY=1050;transition=470},
    @{gender='erkek';view='yan';source='erkek-yandan-dik.png';pivotX=580.0;pivotY=1100;transition=470},
    @{gender='kadin';view='on';source='kadin-onden-renksiz.png';pivotX=579.5;pivotY=1010;transition=520},
    @{gender='erkek';view='on';source='erkek-onden-renksiz.png';pivotX=512.0;pivotY=1105;transition=570}
)
function Read-Png([string]$path) {
    $original=[Drawing.Bitmap]::new($path)
    $width=$original.Width; $height=$original.Height
    $rect=[Drawing.Rectangle]::new(0,0,$width,$height)
    $bitmap=$original.Clone($rect,[Drawing.Imaging.PixelFormat]::Format32bppArgb);$original.Dispose()
    $bits=$bitmap.LockBits($rect,[Drawing.Imaging.ImageLockMode]::ReadOnly,[Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $bytes=[byte[]]::new($width*$height*4)
    for($i=0;$i -lt $height;$i++){[Runtime.InteropServices.Marshal]::Copy([IntPtr]::Add($bits.Scan0,$i*$bits.Stride),$bytes,$i*$width*4,$width*4)}
    $bitmap.UnlockBits($bits);$bitmap.Dispose()
    return @{width=$width;height=$height;bytes=$bytes}
}
function Save-Png([byte[]]$bytes,[string]$path) {
    $bmp=[Drawing.Bitmap]::new($W,$H,[Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $rect=[Drawing.Rectangle]::new(0,0,$W,$H)
    $bits=$bmp.LockBits($rect,[Drawing.Imaging.ImageLockMode]::WriteOnly,[Drawing.Imaging.PixelFormat]::Format32bppArgb)
    for($i=0;$i -lt $H;$i++){[Runtime.InteropServices.Marshal]::Copy($bytes,$i*$W*4,[IntPtr]::Add($bits.Scan0,$i*$bits.Stride),$W*4)}
    $bmp.UnlockBits($bits);$bmp.Save($path,[Drawing.Imaging.ImageFormat]::Png);$bmp.Dispose()
}
foreach($rig in $rigs) {
    $gender=$rig.gender; $view=$rig.view
    $s=Read-Png (Join-Path $ReferenceRoot $rig.source)
    $ox=[int][Math]::Floor(($W-$s.width)/2);$oy=$H-$s.height
    $fixedY=$rig.pivotY+$oy
    $neutral=[KilyaRig]::Pad($s.bytes,$s.width,$s.height,$W,$H,$ox,$oy)
    $series=if($view -eq 'yan'){
        @(@{key='yan-on';dir='yandan-one';sign=1;angles=@(0..15|ForEach-Object {3*$_})},
          @{key='yan-geri';dir='yandan-geriye';sign=-1;angles=@(1..10|ForEach-Object {3*$_})})
    }else{
        @(@{key='on-sag';dir='onden-saga';sign=-1;angles=@(1..10|ForEach-Object {3*$_})},
          @{key='on-sol';dir='onden-sola';sign=1;angles=@(1..10|ForEach-Object {3*$_})})
    }
    if($TestOnly){$series=if($view -eq 'yan'){
      @(@{key='yan-on';dir='yandan-one';sign=1;angles=@(0,24,45)},@{key='yan-geri';dir='yandan-geriye';sign=-1;angles=@(30)})
    }else{
      @(@{key='on-sag';dir='onden-saga';sign=-1;angles=@(30)},@{key='on-sol';dir='onden-sola';sign=1;angles=@(30)})
    }}
    # Front zero degree is a supplemental padded reference, not counted as a requested frame.
    if($view -eq 'on'){
       $nd=Join-Path $OutputRoot "$gender\referans";New-Item -ItemType Directory -Path $nd -Force|Out-Null
       Save-Png $neutral (Join-Path $nd "$gender-on-dik-00.png")
    }
    foreach($ser in $series) {
        $rel="$gender/$($ser.dir)";$folder=Join-Path $OutputRoot ($rel.Replace('/','\'))
        New-Item -ItemType Directory -Path $folder -Force|Out-Null
        foreach($a in $ser.angles) {
            $name=('{0}-{1}-{2:00}.png' -f $gender,$ser.key,[int]$a)
            $path=Join-Path $folder $name
            $screen=[double]($a*$ser.sign)
            $p=[KilyaRig]::Pose($s.bytes,$s.width,$s.height,$W,$H,$ox,$oy,[double]$rig.pivotX,[int]$rig.pivotY,[int]$rig.transition,$screen)
            $mismatch=[KilyaRig]::LowerMismatch($p,$neutral,$W,$H,$fixedY)
            $bounds=[KilyaRig]::Bounds($p,$W,$H)
            if($mismatch -ne 0){throw "$name lower region changed by $mismatch pixels."}
            if($bounds[0] -le 0 -or $bounds[2] -ge $W-1){throw "$name clipped horizontally."}
            Save-Png $p $path
            $records.Add([pscustomobject]@{ file="$rel/$name"; gender=$gender; view=$view; series=$ser.key; angle_deg=[int]$a; screen_rotation_deg=$screen; upper_segment_angle_deg=$screen; canvas_width=$W;canvas_height=$H;source=$rig.source; source_width=$s.width;source_height=$s.height; offset_x=$ox;offset_y=$oy; hip_x=$rig.pivotX+$ox;hip_y=$fixedY;transition_px=$rig.transition;fixed_lower_pixel_mismatches=$mismatch;alpha_bounds=$bounds;file_bytes=(Get-Item -LiteralPath $path).Length })
            Write-Output "$name | lowerMismatch=$mismatch | bbox=$($bounds -join ',')"
        }
    }
}
$manifest=[ordered]@{
  project='KILYA';version='rig-v1';canvas=@{width=$W;height=$H;format='RGBA PNG';alignment='source pixels centered horizontally and bottom-aligned; no scaling'};
  frame_count=$records.Count;
  front_neutral=@('kadin/referans/kadin-on-dik-00.png','erkek/referans/erkek-on-dik-00.png');
  rotation='positive=viewer right; side forward positive; person right negative in front view';
  fixed_region='All decoded source pixels at or below hip_y copied unchanged. Frame angle denotes upper-segment tangent, not a measured medical posture angle.';
  records=$records.ToArray()
}
$manifest|ConvertTo-Json -Depth 8|Set-Content -LiteralPath (Join-Path $OutputRoot 'manifest.json') -Encoding utf8
Write-Output "COMPLETE COUNT=$($records.Count)"
