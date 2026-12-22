$ErrorActionPreference='Stop'
$word=New-Object -ComObject Word.Application
$word.Visible=$false
$word.DisplayAlerts=0
try{
$d=$word.Documents.Open("$PSScriptRoot\draft.html",$false,$false,$false)
$d.SaveAs2("$PSScriptRoot\..\LuanVan_TruongNhaNguyen.docx",16)
foreach($shape in $d.InlineShapes){if($shape.Type -eq 4){$shape.LinkFormat.SavePictureWithDocument=-1;$shape.LinkFormat.BreakLink()}}
$p=$d.PageSetup
$p.PaperSize=7
$p.LeftMargin=85
$p.RightMargin=56
$p.TopMargin=65
$p.BottomMargin=60
$p.DifferentFirstPageHeaderFooter=-1
$null=$d.Sections.Item(1).Footers.Item(1).PageNumbers.Add(1,$false)
foreach($t in $d.Tables){$t.Rows.AllowBreakAcrossPages=0;$t.Rows.Item(1).HeadingFormat=-1;$t.AutoFitBehavior(0)
$widths=switch ($t.Columns.Count) {2 {100,341} 3 {112,159,170} 4 {145,64,160,72} 5 {145,74,74,74,74}}
if($t.Cell(1,1).Range.Text.StartsWith("Ca")){$widths=42,174,159,66}
if($t.Cell(1,1).Range.Text.StartsWith("Màn")){$widths=106,164,171}
if($t.Cell(1,1).Range.Text.StartsWith("Ký")){$widths=65,170,206}
if($t.Cell(1,1).Range.Text.StartsWith("Lớp")){$widths=190,62,70,48,71}
if($t.Cell(1,1).Range.Text.StartsWith("Nhóm nghiệp")){$widths=166,54,166,55}
for($col=1;$col -le $t.Columns.Count;$col++){$t.Columns.Item($col).SetWidth([single]$widths[$col-1],0)}
$t.Range.ParagraphFormat.SpaceAfter=2
$t.Range.ParagraphFormat.SpaceBefore=2}
$r=$d.Content
if($r.Find.Execute('TOCPLACE')){
$r.Text=''
$tc=$d.TablesOfContents.Add($r,$true,1,2)
$tc.Update()
}
$d.Repaginate()
$d.TablesOfContents.Item(1).UpdatePageNumbers()
$d.Save()
$d.ExportAsFixedFormat("$PSScriptRoot\..\LuanVan_TruongNhaNguyen.pdf",17)
$d.ComputeStatistics(2)
$d.InlineShapes.Count
}finally{if($d){$d.Close(0)};$word.Quit()}


