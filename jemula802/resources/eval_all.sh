

cd all

  thrp2=`tail -n 2 thrp_SA2_DA1_AC1_ID_30_saturation__End.m  | grep 100000.0 | awk '{print $6}'`
  thrp3=`tail -n 2 thrp_SA3_DA1_AC1_ID_44_saturation__End.m  | grep 100000.0 | awk '{print $6}'`
  thrp4=`tail -n 2 thrp_SA4_DA1_AC1_ID_58_saturation__End.m  | grep 100000.0 | awk '{print $6}'`
  thrp5=`tail -n 2 thrp_SA5_DA1_AC1_ID_72_saturation__End.m  | grep 100000.0 | awk '{print $6}'`
  thrp6=`tail -n 2 thrp_SA6_DA1_AC1_ID_86_saturation__End.m  | grep 100000.0 | awk '{print $6}'`
  thrp7=`tail -n 2 thrp_SA7_DA1_AC1_ID_100_saturation__End.m  | grep 100000.0 | awk '{print $6}'`
  thrp8=`tail -n 2 thrp_SA8_DA1_AC1_ID_114_saturation__End.m  | grep 100000.0 | awk '{print $6}'`
  thrp9=`tail -n 2 thrp_SA9_DA1_AC1_ID_128_saturation__End.m  | grep 100000.0 | awk '{print $6}'`
  thrp10=`tail -n 2 thrp_SA10_DA1_AC1_ID_142_saturation__End.m  | grep 100000.0 | awk '{print $6}'`
  thrp11=`tail -n 2 thrp_SA11_DA1_AC1_ID_156_saturation__End.m  | grep 100000.0 | awk '{print $6}'`
  thrp12=`tail -n 2 thrp_SA12_DA1_AC1_ID_170_saturation__End.m  | grep 100000.0 | awk '{print $6}'`
  thrp13=`tail -n 2 thrp_SA13_DA1_AC1_ID_184_saturation__End.m  | grep 100000.0 | awk '{print $6}'`
  thrp14=`tail -n 2 thrp_SA14_DA1_AC1_ID_198_saturation__End.m  | grep 100000.0 | awk '{print $6}'`
  thrp15=`tail -n 2 thrp_SA15_DA1_AC1_ID_212_saturation__End.m  | grep 100000.0 | awk '{print $6}'`
  echo Algo6, BlueSky, BroFi, Classic2, FairShare, FindingNash, Freeze, None, PFA, Sneaky, StarFighter, Vincent, Yacmoca, Karma
  echo $thrp2, $thrp3, $thrp4, $thrp5, $thrp6, $thrp7, $thrp8, $thrp9, $thrp10, $thrp11, $thrp12, $thrp13, $thrp14, $thrp15
cd ..








