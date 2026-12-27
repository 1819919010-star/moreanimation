package com.github.JumDa5he.moreanimation.collision.client;

/** 编号在同一部位内从一开始，节号从零开始。单骨的三个区域共用真实骨骼链。 */
record AppendagePart(int chainId,int index,int count,int zone,String[] bones) {}
