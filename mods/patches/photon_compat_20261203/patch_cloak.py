"""Insert Photon deferral inside the release's existing exception-safe cloak draw scope."""


def replace(source, before, after):
    if source.count(before) != 1:
        raise ValueError(f"Unexpected cloak transformer layout for {before!r}")
    return source.replace(before, after)


def patch(source):
    source = replace(source, "var Label = Java.type", "var Jump = Java.type('org.objectweb.asm.tree.JumpInsnNode');\nvar Label = Java.type")
    source = replace(source, "function handDraw(node) {", """function photonFrame(node, frameType, inDraw, onStack) {
    var frame = new Frame(frameType, 0, null, 0, null);
    frame.local.add(node.name);
    frame.local.add('com/mojang/blaze3d/vertex/BufferBuilder');
    frame.local.add('com/mojang/blaze3d/vertex/VertexSorting');
    if (inDraw) {
        frame.local.add('com/mojang/blaze3d/vertex/BufferBuilder$RenderedBuffer');
        frame.local.add('java/lang/Object');
    }
    if (onStack) frame.stack.add('com/mojang/blaze3d/vertex/BufferBuilder$RenderedBuffer');
    return frame;
}

function handDraw(node) {""")
    source = replace(source, "    var token = method.maxLocals;", """    var token = method.maxLocals;
    var originalReturn = null;
    for (var frameIndex = 0; frameIndex < method.instructions.size(); frameIndex++) {
        var candidate = method.instructions.get(frameIndex);
        if (candidate instanceof Frame) originalReturn = candidate;
    }
    if (token !== 4) {
        throw new Error('SSJJRPG: unexpected local count for Photon: ' + token);
    }
    var frameType = originalReturn !== null && originalReturn.type === O.F_NEW ? O.F_NEW : O.F_FULL;
    if (originalReturn !== null) {
        method.instructions.set(originalReturn, photonFrame(node, frameType, false, false));
    }""")
    source = replace(source, "    before.add(start);", """    before.add(start);
    var nativeDraw = new Label();
    before.add(new Insn(O.DUP));
    before.add(new Var(O.ALOAD, 0));
    before.add(new Call(O.INVOKESTATIC, 'cn/ssjjcompat/photon/HeldPhoton', 'tryDefer',
        '(Lcom/mojang/blaze3d/vertex/BufferBuilder$RenderedBuffer;L' + node.name + ';)Z', false));
    before.add(new Jump(O.IFEQ, nativeDraw));
    before.add(new Insn(O.POP));
    before.add(new Jump(O.GOTO, end));
    before.add(nativeDraw);
    if (originalReturn !== null) before.add(photonFrame(node, frameType, true, true));""")
    source = replace(source, "    after.add(end);", "    after.add(end);\n    if (originalReturn !== null) after.add(photonFrame(node, frameType, true, false));")
    source = replace(source, "var frame = new Frame(O.F_FULL, 0, null, 0, null);",
                     "var frame = new Frame(frameType, 0, null, 0, null);")
    return source
