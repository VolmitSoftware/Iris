/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.probe.browser.compile;

import org.teavm.model.BasicBlock;
import org.teavm.model.ClassHolder;
import org.teavm.model.ClassHolderTransformer;
import org.teavm.model.ClassHolderTransformerContext;
import org.teavm.model.Instruction;
import org.teavm.model.MethodHolder;
import org.teavm.model.MethodReference;
import org.teavm.model.Program;
import org.teavm.model.ValueType;
import org.teavm.model.Variable;
import org.teavm.model.instructions.AssignInstruction;
import org.teavm.model.instructions.BinaryInstruction;
import org.teavm.model.instructions.BinaryOperation;
import org.teavm.model.instructions.CastNumberInstruction;
import org.teavm.model.instructions.FloatConstantInstruction;
import org.teavm.model.instructions.InvocationType;
import org.teavm.model.instructions.InvokeInstruction;
import org.teavm.model.instructions.NumericOperandType;
import org.teavm.model.util.DefinitionExtractor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Makes the script build calculate like Java. TeaVM 0.17.1 calculates floats as doubles there, and it writes
 * {@code a + (b - c)} without the brackets.
 */
public final class ScriptArithmetic implements ClassHolderTransformer {
    private static final String NUMBERS = "art.arcane.iris.probe.browser.ScriptNumbers";
    private static final MethodReference ROUND = new MethodReference(NUMBERS, "round", ValueType.FLOAT, ValueType.FLOAT);
    private static final MethodReference GROUP = new MethodReference(NUMBERS, "group", ValueType.DOUBLE, ValueType.DOUBLE);

    @Override
    public void transformClass(ClassHolder type, ClassHolderTransformerContext context) {
        if (type.getName().equals(NUMBERS)) {
            return;
        }
        for (MethodHolder method : type.getMethods()) {
            if (method.getProgram() != null) {
                transform(method.getProgram());
            }
        }
    }

    private static void transform(Program program) {
        List<Instruction> instructions = new ArrayList<>();
        for (BasicBlock block : program.getBasicBlocks()) {
            block.forEach(instructions::add);
        }
        Map<Variable, Instruction> origins = new HashMap<>();
        DefinitionExtractor extractor = new DefinitionExtractor();
        for (Instruction instruction : instructions) {
            instruction.acceptVisitor(extractor);
            for (Variable defined : extractor.getDefinedVariables()) {
                origins.put(defined, instruction);
            }
        }
        for (Instruction instruction : instructions) {
            round(program, instruction);
            if (instruction instanceof BinaryInstruction operation && operation.getOperandType() == NumericOperandType.DOUBLE
                    && losesBrackets(operation.getOperation(), origins.get(operation.getSecondOperand()))) {
                Variable grouped = program.createVariable();
                operation.insertPrevious(call(GROUP, operation.getSecondOperand(), grouped, operation));
                operation.setSecondOperand(grouped);
            }
        }
    }

    /** A parameter, a copy or a result may turn out to be such an operation once TeaVM has inlined methods. */
    private static boolean losesBrackets(BinaryOperation operation, Instruction second) {
        boolean sum = operation == BinaryOperation.ADD;
        if (!sum && operation != BinaryOperation.MULTIPLY) {
            return false;
        }
        if (second instanceof BinaryInstruction inner) {
            return switch (inner.getOperation()) {
                case ADD, SUBTRACT -> sum;
                case MULTIPLY, DIVIDE, MODULO -> !sum;
                default -> false;
            };
        }
        return second == null || second instanceof InvokeInstruction || second instanceof AssignInstruction;
    }

    private static void round(Program program, Instruction instruction) {
        switch (instruction) {
            case FloatConstantInstruction constant when constant.getConstant() != (int) constant.getConstant() ->
                    constant.setReceiver(rounded(program, constant, constant.getReceiver()));
            case CastNumberInstruction cast when cast.getTargetType() == NumericOperandType.FLOAT ->
                    cast.setReceiver(rounded(program, cast, cast.getReceiver()));
            case BinaryInstruction operation when operation.getOperandType() == NumericOperandType.FLOAT
                    && operation.getOperation() != BinaryOperation.COMPARE_GREATER && operation.getOperation() != BinaryOperation.COMPARE_LESS ->
                    operation.setReceiver(rounded(program, operation, operation.getReceiver()));
            default -> {
            }
        }
    }

    /** The variable that takes the result in place of the receiver, which gets it rounded. */
    private static Variable rounded(Program program, Instruction instruction, Variable receiver) {
        Variable exact = program.createVariable();
        instruction.insertNext(call(ROUND, exact, receiver, instruction));
        return exact;
    }

    private static InvokeInstruction call(MethodReference method, Variable argument, Variable receiver, Instruction origin) {
        InvokeInstruction call = new InvokeInstruction();
        call.setType(InvocationType.SPECIAL);
        call.setMethod(method);
        call.setArguments(argument);
        call.setReceiver(receiver);
        call.setLocation(origin.getLocation());
        return call;
    }
}
