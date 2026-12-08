import { Box, Stack, Typography } from '@mui/material';
import { Controller, type Control } from 'react-hook-form';
import { AttributeField } from '../../entities/attribute/fields/AttributeField';
import { validateAttributeValue } from '../../entities/attribute/formValue';
import type { CategoryAttribute } from '../../entities/attribute/types';
import { attributeFieldName, type ProductFormValues } from './formModel';

interface DynamicAttributeFormProps {
  definitions: CategoryAttribute[];
  control: Control<ProductFormValues>;
}

/** Renders whatever attributes the selected category defines; nothing here is category-specific. */
export function DynamicAttributeForm({ definitions, control }: DynamicAttributeFormProps) {
  if (definitions.length === 0) {
    return (
      <Typography variant="body2" color="text.secondary">
        This category has no attributes.
      </Typography>
    );
  }

  const required = definitions.filter((d) => d.required);
  const optional = definitions.filter((d) => !d.required);

  return (
    <Stack spacing={3}>
      {required.length > 0 ? <AttributeGroup title="Required attributes" definitions={required} control={control} /> : null}
      {optional.length > 0 ? <AttributeGroup title="Optional attributes" definitions={optional} control={control} /> : null}
    </Stack>
  );
}

function AttributeGroup({ title, definitions, control }: { title: string } & DynamicAttributeFormProps) {
  return (
    <Box component="section" aria-label={title}>
      <Typography variant="h3" component="h3" sx={{ mb: 1.5 }}>
        {title}
      </Typography>
      <Box sx={{ display: 'grid', gap: 2, gridTemplateColumns: { xs: '1fr', md: '1fr 1fr' } }}>
        {definitions.map((definition) => (
          <Controller
            key={definition.id}
            name={attributeFieldName(definition.id)}
            control={control}
            defaultValue={[]}
            rules={{ validate: (value) => validateAttributeValue(definition, value) }}
            render={({ field, fieldState }) => (
              <AttributeField
                definition={definition}
                value={field.value ?? []}
                onChange={field.onChange}
                onBlur={field.onBlur}
                required={definition.required}
                error={fieldState.error?.message}
                helperText={helperFor(definition)}
              />
            )}
          />
        ))}
      </Box>
    </Box>
  );
}

function helperFor(definition: CategoryAttribute): string | undefined {
  const parts: string[] = [];
  if (definition.required) parts.push('Required for ACTIVE');
  if (definition.inherited) parts.push('Inherited from a parent category');
  return parts.length > 0 ? parts.join(' · ') : undefined;
}
